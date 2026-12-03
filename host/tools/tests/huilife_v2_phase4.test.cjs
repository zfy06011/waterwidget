const assert = require("node:assert/strict");
const {readFileSync} = require("node:fs");
const {join} = require("node:path");
const {test} = require("node:test");
const {createContext, runInContext} = require("node:vm");

const source = readFileSync(process.env.FLOW_WORKER ||
  join(__dirname, "../../../plugins/huilife/v2/runtime/worker.js"), "utf8");

function fixture(result) {
  const calls = [];
  const context = createContext({ww: {async invoke(method, params) {
    calls.push(JSON.parse(JSON.stringify({method, ...params})));
    return result;
  }}});
  runInContext(source, context);
  return {calls, run: (action, payload) => context.onEvent({action, payload})};
}

test("the declared background entry submits exactly one account job", async () => {
  const h = fixture({status: "started"});
  assert.equal((await h.run("runDailyPoints")).status, "started");
  assert.deepEqual(h.calls, [{method: "localTask.run"}]);
});

test("the widget reads device state and publishes text without sending any device action", async () => {
  for (const [state, ready, text] of [
    ["idle", false, "请先配置出水设备"],
    ["starting", true, "正在启动"],
    ["running", true, "正在取水"],
    ["stopping", true, "正在停止并核对账单"]
  ]) {
    const h = fixture({state, ready});
    assert.equal((await h.run("renderWaterStatus")).text, text);
    assert.deepEqual(h.calls, [{method: "localDevice.state", type: "flow"}]);
  }
});

test("daily schedule uses the signed job name and rejects out-of-range times", async () => {
  const h = fixture({enabled: true, minute: 540});
  await assert.rejects(h.run("scheduleOn", {minute: 1440}), /请选择有效时间/);
  assert.equal(h.calls.length, 0);
  await h.run("scheduleOn", {minute: 540});
  await h.run("scheduleOff");
  assert.deepEqual(h.calls, [
    {method: "schedule.set", job: "dailyPoints", minute: 540},
    {method: "schedule.disable", job: "dailyPoints"}
  ]);
});
