"use strict";
const element = id => document.getElementById(id);
const states = {idle: "待机", starting: "正在启动", running: "正在取水", stopping: "正在停止并核对账单"};
let busy = false;
let refreshTimer = 0;
let device = {};

function render(value) {
  if (value.theme) document.documentElement.dataset.theme = value.theme;
  if (value.device) device = value.device;
  if (value.page === "tasks") element("tasks").scrollIntoView();
  element("state").textContent = device.state === "idle" && !device.ready
    ? "请先登录并在宿主选定设备"
    : states[device.state] || "设备状态未知";
  element("start").disabled = busy || !device.ready || device.state !== "idle";
  element("stop").disabled = busy || device.state !== "running";
  for (const id of ["setup", "refresh"]) element(id).disabled = busy;
}

async function run(action) {
  if (busy) return;
  clearTimeout(refreshTimer);
  busy = true;
  render({});
  try {
    const value = await WaterWidget.run(action);
    render(value);
    if (action === "start" || action === "stop") {
      const messages = {
        submitted: action === "start" ? "启动请求已提交，请查看设备状态。" : "停止请求已提交，请核对出水状态。",
        busy: "已有取水会话。", cancelled: "已取消。", changed: "所选设备已变化，请刷新后重试。",
        unconfirmed: "停止结果待核对，请查看设备。", notReady: "当前状态无法停止，请刷新确认。", failed: "启动请求未成功提交。"
      };
      element("message").textContent = messages[value.status] || "请核对设备状态。";
    }
  } catch (error) {
    element("message").textContent = error.message;
  } finally {
    busy = false;
    render({});
    if (["starting", "stopping"].includes(device.state)) {
      refreshTimer = setTimeout(() => { if (!document.hidden) run("refresh"); }, 2200);
    }
  }
}

for (const id of ["start", "stop", "setup", "refresh"]) element(id).onclick = () => run(id);
document.addEventListener("visibilitychange", () => { if (!document.hidden) run("refresh"); });

const taskMessages = {
  started: "任务已提交。请查看系统任务通知或刷新状态。",
  already_running: "已有任务正在执行。", risk_not_confirmed: "请先确认任务风险。",
  no_accounts: "请先登录可用账号。", failed: "任务暂无法启动。",
  cancelled: "已取消。", riskRequired: "请先确认任务风险。",
  legacyEnabled: "旧入口有自动任务计划，请先到旧入口停用。",
  permissionRequired: "请先在系统设置允许闹钟。", opened: "已打开系统权限页。",
  granted: "系统闹钟权限已授予。", blocked: "后台执行受限，请检查授权、账号和旧计划。",
  unconfirmed: "后台提交结果待确认，请查看任务通知。"
};

function formatMinute(minute) {
  return `${String(Math.floor(minute / 60)).padStart(2, "0")}:${String(minute % 60).padStart(2, "0")}`;
}

async function task(action) {
  if (busy) return;
  clearTimeout(refreshTimer);
  busy = true;
  const controls = [...document.querySelectorAll("button")];
  controls.forEach(button => button.disabled = true);
  element("task-message").textContent = "正在处理…";
  try {
    const time = element("scheduleTime").value.split(":").map(Number);
    const payload = action === "scheduleOn" ? {minute: time[0] * 60 + time[1]} : {};
    const value = await WaterWidget.run(action, payload);
    if (typeof value.consented === "boolean") {
      element("task-state").textContent = [
        value.consented ? "已确认任务风险" : "尚未确认任务风险",
        value.running ? "正在运行" : "当前未运行"
      ].join(" · ");
    }
    if (typeof value.enabled === "boolean") {
      element("scheduleTime").value = formatMinute(value.minute);
      const last = taskMessages[value.last] || (value.last === "triggered" ? "已触发，执行结果待核对" : "");
      element("schedule-state").textContent = [
        value.enabled ? "已启用，计划时间 " + formatMinute(value.minute) : "已停用",
        value.permitted ? "" : "缺少系统闹钟权限", last
      ].filter(Boolean).join(" · ");
    }
    element("task-message").textContent = taskMessages[value.status] || "";
  } catch (error) {
    element("task-message").textContent = error.message;
  } finally {
    busy = false;
    controls.forEach(button => button.disabled = false);
    render({});
    if (["starting", "stopping"].includes(device.state) && !document.hidden) {
      refreshTimer = setTimeout(() => run("refresh"), 2200);
    }
  }
}

for (const id of ["readTask", "risk", "runPoints", "alarmPermission", "scheduleOn", "scheduleOff", "readSchedule"]) {
  element(id).onclick = () => task(id);
}
run("initialize");
