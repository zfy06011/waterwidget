const assert = require("node:assert/strict");
const {readFileSync} = require("node:fs");
const {join} = require("node:path");
const {test} = require("node:test");
const {createContext, runInContext} = require("node:vm");

const source = readFileSync(process.env.WEILAI_WORKER ||
  join(__dirname, "../../../plugins/weilai-campus/v2/runtime/worker.js"), "utf8");
const success = data => ({status: 200, body: {code: "SUCCESS", data}});

function host() {
  const calls = [];
  const entries = new Map();
  const fixtures = {
    profile: () => success({originalUserId: "person-test", bindSchoolId: "campus-test"}),
    device: () => success({deviceCode: "THING_1", isOnline: 1, isWorking: 0}),
    workModes: () => success({workModes: [{workModeInfo: {id: "mode-test", price: "4.50", workModeDisplayName: "测试模式"}}]}),
    start: () => success({orderNo: "device-order"}),
    orders: () => success({records: [
      {orderNo: "device-active", orderStatus: 3, payTimestamp: 1},
      {orderNo: "device-closed", orderStatus: 5, payTimestamp: 1},
      {orderNo: "device-unpaid", orderStatus: 0, payTimestamp: 0},
    ]}),
    pause: () => success({}), stop: () => success({}), cancel: () => success({}),
    rechargeOptions: () => success({isEnableRecharge: 1, rechargeConfigs: [
      {id: "tier-test", configType: 1, rechargeAmount: "30.00", payAmount: "20.00"},
    ]}),
    createRecharge: () => success({orderNo: "recharge-order"}),
    getOrder: body => success(body.useScene === "paydevice"
      ? {deviceOrderDto: {orderNo: body.orderNo, orderStatus: 0, payableAmount: "4.50"}}
      : {rechargeOrderDto: {orderNo: body.orderNo, orderStatus: 0, payableAmount: "20.00"}}),
    payMethods: () => success([{payFn: "payByAbc", name: "测试 H5", isMask: 0},
      {payFn: "payByWechat", name: "未接入渠道"}, {payFn: "payByBalance", name: "不可用余额", isMask: 1}]),
    pay: () => ({...success({}), providers: ["https"]}),
  };
  const context = createContext({ww: {
    async invoke(method, params) {
      calls.push({method, ...params});
      if (method === "storage.get") return {value: entries.get(params.key) || ""};
      if (method === "storage.set") { entries.set(params.key, params.value); return {value: params.value}; }
      if (method === "checkout.open") return {opened: params.provider === "https"};
      if (method === "network.request") {
        assert.ok(fixtures[params.operation], `unexpected operation ${params.operation}`);
        return fixtures[params.operation](params.body);
      }
      throw Error(`Unexpected method ${method}`);
    }
  }});
  runInContext(source, context);
  return {calls, fixtures, async run(action, payload = {}) {
    const start = calls.length;
    const response = await context.onEvent({action, payload});
    assert.ok(calls.length - start <= 8, "per-event host call budget");
    return JSON.parse(JSON.stringify(response));
  }};
}

const recharge = {optionId: "tier-test", amountMinor: 2000};
const device = {deviceCode: "THING_1", optionId: "mode-test", amountMinor: 450};

test("recharge creates once, launches only the selected checkout, and checks provider status", async () => {
  const h = host();
  const options = await h.run("rechargeOptions");
  assert.equal(options.options[0].price, "¥20.00");
  const created = await h.run("createRecharge", recharge);
  assert.equal(created.order.no, "recharge-order");
  assert.equal((await h.run("createRecharge", recharge)).order.no, created.order.no);
  assert.equal(h.calls.filter(x => x.operation === "createRecharge").length, 1);
  assert.deepEqual((await h.run("cashier")).methods.map(x => x.id), ["payByAbc"]);
  assert.match((await h.run("pay", {method: "payByAbc"})).message, /查询服务端/);
  assert.equal(h.calls.filter(x => x.method === "checkout.open").length, 1);
  assert.match((await h.run("pay", {method: "payByAbc"})).message, /不能再次/);
  assert.match((await h.run("cashier")).message, /暂未确认/);
  h.fixtures.getOrder = () => success({rechargeOrderDto: {orderNo: "recharge-order", orderStatus: 5, paidAmount: "20.00"}});
  assert.match((await h.run("cashier")).message, /已确认支付/);
  assert.match((await h.run("cashier")).message, /没有待核对/);
});

test("provider amount changes block payment, and network ambiguity blocks resubmission", async () => {
  const h = host();
  await h.run("createRecharge", recharge);
  const previous = h.fixtures.getOrder;
  h.fixtures.getOrder = () => success({rechargeOrderDto: {orderStatus: 0, payableAmount: "99.00"}});
  assert.match((await h.run("pay", {method: "payByAbc"})).message, /已变化/);
  assert.equal(h.calls.filter(x => x.operation === "pay").length, 0);
  h.fixtures.getOrder = previous;
  h.fixtures.pay = () => { throw Error("fixture timeout"); };
  assert.match((await h.run("pay", {method: "payByAbc"})).message, /待核对/);
  await h.run("pay", {method: "payByAbc"});
  assert.equal(h.calls.filter(x => x.operation === "pay").length, 1);
});

test("cancelled confirmation permits another deliberate attempt", async () => {
  const h = host();
  h.fixtures.createRecharge = () => ({cancelled: true});
  assert.match((await h.run("createRecharge", recharge)).message, /未提交订单/);
  h.fixtures.createRecharge = () => success("recharge-order");
  assert.equal((await h.run("createRecharge", recharge)).order.no, "recharge-order");
  h.fixtures.pay = () => ({cancelled: true});
  assert.match((await h.run("pay", {method: "payByAbc"})).message, /未提交支付/);
  assert.equal((await h.run("cashier")).methods.length, 1);
});

test("missing order number stays pending and does not reopen the order call", async () => {
  const h = host();
  h.fixtures.createRecharge = () => { throw Error("fixture timeout"); };
  assert.equal((await h.run("createRecharge", recharge)).order.no, "");
  assert.match((await h.run("createRecharge", recharge)).message, /核对上一笔/);
  assert.match((await h.run("cashier")).message, /核对官方订单/);
  assert.equal(h.calls.filter(x => x.operation === "createRecharge").length, 1);
});

test("device availability and current tariff are revalidated before creating an order", async () => {
  const h = host();
  assert.equal((await h.run("modes", device)).modes[0].price, "¥4.50");
  assert.match((await h.run("start", {...device, amountMinor: 123})).message, /已变化/);
  h.fixtures.device = () => success({deviceCode: "THING_1", isOnline: 1, isWorking: 1});
  await assert.rejects(h.run("start", device), /未确认该设备可使用/);
  assert.equal(h.calls.filter(x => x.operation === "start").length, 0);
  h.fixtures.device = () => success({deviceCode: "THING_1", isOnline: 1, isWorking: 0});
  assert.equal((await h.run("start", device)).order.kind, "device");
  assert.equal(h.calls.find(x => x.operation === "start").body.workModeId, "mode-test");
  assert.equal((await h.run("cashier")).methods.length, 1);
  assert.equal(h.calls.find(x => x.operation === "getOrder").body.useScene, "paydevice");
});

test("only a current account order with an eligible state allows device controls", async () => {
  const h = host();
  await h.run("stop", {orderNo: "other-account-order"});
  await h.run("stop", {orderNo: "device-closed"});
  assert.equal(h.calls.filter(x => x.operation === "stop").length, 0);
  assert.match((await h.run("pause", {orderNo: "device-active"})).message, /已接收/);
  assert.match((await h.run("stop", {orderNo: "device-active"})).message, /已接收/);
  assert.match((await h.run("cancel", {orderNo: "device-unpaid"})).message, /已接收/);
});
