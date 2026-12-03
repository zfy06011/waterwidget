const clientId = "a0fde49577c93a043850b3264d2560f33";
const phonePattern = /^1[3-9][0-9]{9}$/;

function deviceCode(raw) {
  const input = String(raw || "").trim();
  const query = /[?&]deviceCode=([^&#]{1,192})/.exec(input);
  const code = query ? decodeURIComponent(query[1]) : input;
  if (!/^[a-zA-Z0-9][a-zA-Z0-9_-]{1,63}$/.test(code)) throw new Error("无效的设备编号");
  return code;
}

async function onEvent({action, page, theme, payload = {}}) {
  if (action === "probe") return {ready: true};
  if (action === "initialize") return {page, theme, ...await ww.invoke("vault.status")};
  if (action === "logout") return ww.invoke("vault.clear");
  if (action === "scan") {
    const {text} = await ww.invoke("camera.scan");
    return {deviceCode: text ? deviceCode(text) : ""};
  }
  if (action === "send" || action === "login") {
    const phone = String(payload.phone || "").trim();
    if (!phonePattern.test(phone)) throw new Error("请输入有效手机号");
    if (action === "send") {
      const reply = await ww.invoke("network.request", {operation: "sendCode", body: {phone}});
      const challenge = reply.body?.data;
      if (reply.status !== 200 || reply.body?.code !== "SUCCESS" || typeof challenge !== "string" || challenge.length > 1024) {
        return {message: "验证码请求未成功，请稍后重试。"};
      }
      return {challenge, message: "验证码已请求，请查看短信。"};
    }
    const verificationCode = String(payload.code || "").trim();
    const verificationKey = String(payload.challenge || "");
    if (!/^[0-9]{4,8}$/.test(verificationCode) || !verificationKey || verificationKey.length > 1024) {
      throw new Error("请获取并输入有效验证码");
    }
    const result = await ww.invoke("network.request", {
      operation: "login", body: {phone, verificationCode, verificationKey, appId: clientId}
    });
    return {signedIn: Boolean(result.signedIn), message: result.signedIn ? "登录成功。" : "验证未通过，请检查验证码。"};
  }
  if (action === "device") {
    const code = deviceCode(payload.deviceCode);
    const reply = await ww.invoke("network.request", {operation: "device", body: {deviceCode: code}});
    if (reply.status === 401 || reply.body?.code === "101001") {
      await ww.invoke("vault.clear");
      return {signedIn: false, message: "登录已失效，请重新登录。"};
    }
    const data = reply.body?.data;
    if (reply.status !== 200 || reply.body?.code !== "SUCCESS" || !data || typeof data !== "object") {
      return {message: "服务未返回设备详情。"};
    }
    return {
      device: {
        code, name: String(data.deviceName || data.name || code).slice(0, 100),
        location: String(data.location || data.position || data.areaName || "").slice(0, 200),
      }
    };
  }
  switch (action) {
    case "modes": return {modes: await deviceModes(deviceCode(payload.deviceCode))};
    case "orders": return {orders: await orders()};
    case "pause": case "stop": case "cancel": return control(action, payload.orderNo);
    case "rechargeOptions": return {options: await rechargeOptions(await account())};
    case "start": case "createRecharge": return create(action, payload);
    case "cashier": return cashier();
    case "pay": return pay(payload.method);
    case "clearJournal": {
      const owner = await account();
      const record = await pending(owner);
      if (record) await savePending(owner, null);
      return {message: "已清除本地待核对记录。"};
    }
    default: throw new Error("未知操作");
  }
}

const scenes = {device: "paydevice", recharge: "charge"};
const channels = new Set(["payByBalance", "payByAliPay", "payByAbc"]);
const controlLabel = {pause: "暂停或继续设备", stop: "结束设备使用", cancel: "取消设备订单"};

function money(value) {
  const match = /^([0-9]{1,7})(?:\.([0-9]{1,2}))?$/.exec(String(value ?? ""));
  return match ? Number(match[1]) * 100 + Number((match[2] || "").padEnd(2, "0")) : null;
}

function yuan(minor) {
  return `¥${Math.floor(minor / 100)}.${String(minor % 100).padStart(2, "0")}`;
}

function serverId(value) {
  return /^[a-zA-Z0-9_-]{1,100}$/.test(String(value ?? "")) ? String(value) : "";
}

async function api(operation, body = {}, summary = "") {
  return ww.invoke("network.request", {operation, body, summary});
}

function data(reply) {
  if (reply.cancelled) throw new Error("已取消");
  if (reply.status !== 200 || reply.body?.code !== "SUCCESS") {
    throw new Error("服务查询未成功，请检查登录后重试。");
  }
  return reply.body.data;
}

async function account() {
  const profile = data(await api("profile"));
  const user = serverId(profile?.originalUserId || profile?.id);
  const school = serverId(profile?.bindSchoolId);
  if (!user || !school) throw new Error("请先登录并绑定校园。");
  return {user, school};
}

function journalKey(owner) { return `checkout.${owner.user}`.slice(0, 48); }

async function pending(owner) {
  const {value} = await ww.invoke("storage.get", {key: journalKey(owner)});
  if (!value) return null;
  const record = JSON.parse(value);
  if (record.owner !== owner.user) throw new Error("请使用订单所属账号查询。");
  return record;
}

async function savePending(owner, record) {
  return ww.invoke("storage.set", {key: journalKey(owner), value: record ? JSON.stringify({...record, owner: owner.user}) : ""});
}

function view(record) {
  return {order: {no: record.no || "", kind: record.kind, amount: yuan(record.amount), attempted: Boolean(record.attempted)}};
}

async function deviceModes(code) {
  const device = data(await api("device", {deviceCode: code}));
  if (String(device?.deviceCode || device?.machineCode || "") !== code ||
      ![1, "1"].includes(device?.isOnline) || ![0, "0"].includes(device?.isWorking) ||
      Number(device.deactivated || 0) !== 0 || Number(device.isAlarm || 0) !== 0) {
    throw new Error("服务器未确认该设备可使用。");
  }
  const response = data(await api("workModes", {deviceCode: code}));
  return (Array.isArray(response?.workModes) ? response.workModes : []).slice(0, 24)
    .map(item => item.workModeInfo).filter(Boolean)
    .map(mode => ({
      id: serverId(mode.id), minor: money(mode.price),
      label: String(mode.workModeDisplayName || mode.realWorkModelName || "计费模式").slice(0, 80)
    }))
    .filter(mode => mode.id && mode.minor !== null)
    .map(mode => ({...mode, price: yuan(mode.minor)}));
}

async function rechargeOptions(owner) {
  const config = data(await api("rechargeOptions", {id: owner.school}));
  if (Number(config?.isEnableRecharge) !== 1) return [];
  return (Array.isArray(config.rechargeConfigs) ? config.rechargeConfigs : []).slice(0, 24)
    .map(item => ({
      id: serverId(item.id), type: item.configType,
      credit: money(item.rechargeAmount), minor: money(item.payAmount)
    }))
    .filter(item => item.id && Number.isInteger(item.type) && item.credit !== null && item.minor > 0)
    .map(item => ({...item, label: `充值 ${yuan(item.credit)}`, price: yuan(item.minor)}));
}

async function orders() {
  const result = data(await api("orders", {pageNo: 1, pageSize: 12, orderStatus: "0"}));
  return (Array.isArray(result?.records) ? result.records : []).slice(0, 12)
    .filter(item => serverId(item.orderNo))
    .map(item => {
      const status = Number.isInteger(item.orderStatus) ? item.orderStatus : null;
      const paid = Number(item.payTimestamp) > 0;
      return {
        no: serverId(item.orderNo),
        label: String(item.deviceWorkModeName || item.deviceCode || "设备订单").slice(0, 80),
        status: status === 5 ? "已结束" : status === 12 ? "已关闭" : status === 0 ? "待支付" : "请核对设备状态",
        controls: status === 0 && !paid ? ["cancel"] :
          status !== null && ![0, 5, 12].includes(status) && paid ? ["pause", "stop"] : [],
      };
    });
}

async function control(action, rawOrder) {
  const no = serverId(rawOrder);
  const selected = (await orders()).find(order => order.no === no);
  if (!selected?.controls.includes(action)) return {message: "订单状态已变化，请刷新订单。"};
  try {
    const result = await api(action, {orderNo: no}, `${controlLabel[action]} · ${selected.label}`);
    if (result.cancelled) return {message: "已取消操作。"};
    return {message: result.status === 200 && result.body?.code === "SUCCESS"
      ? "服务器已接收操作，请刷新订单确认设备状态。"
      : "服务器未确认操作结果。请刷新订单后再处理。"};
  } catch (_) {
    return {message: "操作结果未知，请先刷新订单，避免重复操作。"};
  }
}

async function create(action, payload) {
  const owner = await account();
  const existing = await pending(owner);
  if (existing) return {...view(existing), message: "请先核对上一笔订单。"};
  const kind = action === "start" ? "device" : "recharge";
  const code = kind === "device" ? deviceCode(payload.deviceCode) : "";
  const options = kind === "device" ? await deviceModes(code) : await rechargeOptions(owner);
  const selected = options.find(option => option.id === payload.optionId && option.minor === payload.amountMinor);
  if (!selected) return {message: "价格、设备状态或档位已变化，请刷新后重新选择。"};
  const record = {kind, amount: selected.minor};
  await savePending(owner, record);
  try {
    const result = kind === "device"
      ? await api("start", {deviceCode: code, workModeId: selected.id}, `${selected.label}，${selected.price}`)
      : await api("createRecharge", {
        configType: selected.type, originalUserId: owner.user, rechargeConfigId: selected.id, schoolId: owner.school
      }, `${selected.label}，应付 ${selected.price}`);
    if (result.cancelled) {
      await savePending(owner, null);
      return {message: "已取消，未提交订单。"};
    }
    if (result.status === 200 && result.body?.code === "SUCCESS") {
      record.no = serverId(typeof result.body.data === "object" ? result.body.data?.orderNo : result.body.data);
      if (record.no) {
        await savePending(owner, record);
        return {...view(record), message: "待支付订单已创建，请先查询收银台。"};
      }
    }
  } catch (_) {
    // An interrupted response cannot distinguish an accepted request from a dropped request.
  }
  return {...view(record), message: "未取得可确认的订单号，请在官方订单中核对后再清除记录。"};
}

async function status(record) {
  const result = data(await api("getOrder", {orderNo: record.no, useScene: scenes[record.kind]}));
  const dto = record.kind === "device" ? result?.deviceOrderDto : result?.rechargeOrderDto;
  if (!dto || (dto.orderNo && String(dto.orderNo) !== record.no)) return {state: "unknown"};
  if (dto.orderStatus === 12 || (dto.refundNo && dto.refundNo !== "null")) return {state: "closed"};
  if (Number(dto.payTimestamp) > 0 || dto.orderStatus === 5) {
    const amount = money(dto.paidAmount) ?? money(dto.payableAmount);
    if (amount !== record.amount) return {state: "unknown"};
    return {state: "paid"};
  }
  const amount = money(dto.payableAmount ?? dto.payAmount);
  return {state: dto.orderStatus === 0 && amount === record.amount ? "pending" : "unknown"};
}

async function methods(owner, record) {
  const result = data(await api("payMethods", {schoolId: owner.school, useScene: scenes[record.kind], orderNo: record.no}));
  return (Array.isArray(result) ? result : []).filter(method =>
    Number(method.isMask || 0) === 0 &&
    (channels.has(method.payFn) || /^lakalaPay[A-Za-z0-9_-]{0,35}$/.test(method.payFn))
  ).slice(0, 12).map(method => ({id: method.payFn, title: String(method.name || method.payFn).slice(0, 64)}));
}

async function cashier() {
  const owner = await account();
  const record = await pending(owner);
  if (!record) return {message: "没有待核对的本地订单。"};
  if (!record.no) return {...view(record), message: "订单号未确认，请核对官方订单后手动清除。"};
  const result = await status(record);
  if (result.state === "paid" || result.state === "closed") {
    await savePending(owner, null);
    return {message: result.state === "paid" ? "服务端已确认支付。" : "服务端显示订单已关闭。"};
  }
  if (result.state === "unknown") return {...view(record), message: "订单状态或金额未确认，请稍后查单。"};
  if (record.attempted) return {...view(record), message: "已提交支付请求。暂未确认结果，请再次查单。"};
  return {...view(record), methods: await methods(owner, record), message: "订单待支付，请选择可用方式。"};
}

async function pay(rawMethod) {
  const owner = await account();
  const record = await pending(owner);
  if (!record?.no || record.attempted) return {message: "当前订单不能再次提交支付，请先查单。"};
  const current = await status(record);
  if (current.state !== "pending") return {...view(record), message: "订单状态或金额已变化，请重新查询。"};
  const selected = (await methods(owner, record)).find(method => method.id === rawMethod);
  if (!selected) return {...view(record), message: "支付方式不可用，请重新查询。"};
  record.attempted = true;
  await savePending(owner, record);
  try {
    const result = await api("pay", {orderNo: record.no, payMode: selected.id, payScene: scenes[record.kind]},
      `${selected.title}，应付 ${yuan(record.amount)}`);
    if (result.cancelled) {
      record.attempted = false;
      await savePending(owner, record);
      return {...view(record), message: "已取消，未提交支付。"};
    }
    if (Number(result.body?.data?.isDialog) !== 1 && result.status === 200 && result.body?.code === "SUCCESS") {
      const provider = selected.id === "payByAliPay" ? "alipay" : "https";
      if (selected.id !== "payByBalance" && result.providers?.includes(provider)) {
        const {opened} = await ww.invoke("checkout.open", {provider});
        return {...view(record), message: opened ? "返回插件后请查询服务端支付结果。" : "收银台未打开，请查单。"};
      }
    }
  } catch (_) {
    // Preserve the attempt when the result might already have reached the merchant.
  }
  return {...view(record), message: "支付结果待核对，请查单，避免重复提交。"};
}
