const challengePattern = /^[a-fA-F0-9]{32}$/;
const activityPattern = /^[A-Za-z0-9_-]{1,64}$/;
const duration = 120000;

function text(value, limit) {
  return typeof value === "string" ? value.trim().slice(0, limit) : "";
}

function request(operation, params = {}) {
  return ww.invoke("network.request", {operation, ...params});
}

function qrPayload(destination, challenge) {
  if (typeof destination !== "string" || destination.length > 800 || /[\\\s]/.test(destination)) return "";
  const match = /^https?:\/\/(www\.5idream\.net|5idream\.net|apph5\.5idream\.net)(\/[^#]*)?$/i.exec(destination);
  if (!match || /[?&]securityId=/i.test(destination)) return "";
  const base = "https://" + match[1].toLowerCase() + (match[2] || "/");
  return JSON.stringify({qrCode: base + (base.includes("?") ? "&" : "?") + "securityId=" + challenge, qrType: "4"});
}

async function loginState() {
  try {
    return await ww.invoke("vault.status");
  } catch (_) {
    return {signedIn: false};
  }
}

async function startLogin() {
  const response = await request("challenge");
  const result = response.body?.result;
  const id = result?.securityId;
  if (response.status !== 200 || !challengePattern.test(String(id || ""))) {
    return {message: "服务未返回有效登录二维码，请稍后重试。"};
  }
  const content = qrPayload(result.url, String(id));
  if (!content) return {message: "服务返回的二维码地址不可用。"};
  const qr = await ww.invoke("code.qr", {text: content});
  return {qr, challenge: String(id), expiresAt: Date.now() + duration, message: "请使用到梦空间官方 App 扫码。"};
}

async function pollLogin(payload) {
  const id = String(payload.challenge || "");
  const expiry = payload.expiresAt;
  const now = Date.now();
  if (!challengePattern.test(id) || !Number.isSafeInteger(expiry) || expiry <= now || expiry > now + duration) {
    return {expired: true, message: "二维码已过期，请重新获取。"};
  }
  const result = await request("poll", {query: {securityId: id}});
  return result.signedIn
    ? {signedIn: true, message: "扫码登录成功，账号核验通过。"}
    : {message: "尚未确认登录，请在官方 App 完成扫码确认后重试。"};
}

async function verifyAccount() {
  const before = await loginState();
  if (!before.signedIn) return {signedIn: false, message: "请先扫码登录。"};
  const result = await request("profile");
  if (!result.verified) {
    return {signedIn: result.signedIn === true, message: result.signedIn
      ? "账号暂时无法核验，请稍后重试。" : "账号会话已失效，请重新扫码。"};
  }
  const campus = text(result.fields?.school, 100) || text(result.fields?.college, 100);
  return {signedIn: true, message: campus ? "核验通过 · " + campus : "本人账号核验通过。"};
}

async function activities(rawPage) {
  const page = Number.isInteger(rawPage) && rawPage >= 1 && rawPage <= 99 ? rawPage : 1;
  const result = await request("events", {query: {page, rows: 10}});
  const data = result.body;
  if (result.status !== 200 || !Array.isArray(data?.rows)) {
    return {message: "暂时无法读取活动列表，请稍后重试。"};
  }
  const rows = data.rows.slice(0, 50).filter(row => row && activityPattern.test(String(row.id ?? "")));
  return {
    page, hasMore: page < Math.min(99, Number(data.total || 1)),
    activities: rows.map(row => ({
      id: String(row.id),
      title: text(row.activityName, 100) || "公开活动",
      date: text(row.startDateStr, 100)
    })),
    message: rows.length ? "" : "暂无公开活动。"
  };
}

async function details(rawId) {
  const id = String(rawId ?? "");
  if (!activityPattern.test(id)) return {message: "活动编号无效。"};
  const result = await request("detail", {body: {id}});
  if (result.cancelled) return {message: "已取消读取详情。"};
  const item = result.body?.result || result.body?.data;
  if (result.status !== 200 || !item || typeof item !== "object" || !text(item.activityName, 100)) {
    return {message: "暂时无法读取该活动详情。"};
  }
  return {
    detail: {
      title: text(item.activityName, 100),
      date: text(item.startDateStr, 120),
      summary: text(item.activityAbstract, 2000)
    }
  };
}

async function onEvent({action, page, theme, payload = {}}) {
  switch (action) {
    case "probe": return {ready: true};
    case "initialize": return {page, theme, ...await loginState()};
    case "startLogin": return startLogin();
    case "pollLogin": return pollLogin(payload);
    case "verifyAccount": return verifyAccount();
    case "logout": return {...await ww.invoke("vault.clear"), message: "该插件会话已清除。"};
    case "activities": return activities(payload.page);
    case "detail": return details(payload.id);
    default: throw Error("未知操作");
  }
}
