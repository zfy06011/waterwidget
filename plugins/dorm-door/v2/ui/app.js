"use strict";
const element = id => document.getElementById(id);
const receipts = {confirmed: "门锁已确认打开", unconfirmed: "未收到开门回执，请核对门锁", failed: "开门失败", busy: "操作处理中"};
let busy = false;
let device = {};

function render(value) {
  if (value.theme) document.documentElement.dataset.theme = value.theme;
  if (value.device) device = value.device;
  if (typeof device.bound === "boolean") {
    element("state").textContent = !device.bound ? "请先通过宿主绑定门锁" :
      !device.permission ? "等待附近设备权限" : !device.bluetooth ? "请在系统设置中开启蓝牙" : "已绑定，可开门";
  }
  element("receipt").textContent = receipts[device.receipt] ? `最近回执：${receipts[device.receipt]}` : "";
  element("unlock").disabled = busy || device.ready !== true || device.receipt === "busy";
  element("permission").hidden = device.permission === true;
  for (const id of ["permission", "setup", "refresh"]) element(id).disabled = busy;
}

async function run(action) {
  if (busy) return;
  busy = true;
  render({});
  try {
    const value = await WaterWidget.run(action);
    render(value);
    if (value.status) {
      const messages = {cancelled: "已取消。", denied: "附近设备权限尚未授予。", changed: "绑定或蓝牙状态已变化，请刷新。"};
      element("message").textContent = messages[value.status] || receipts[value.status] || "";
    }
  } catch (error) {
    element("message").textContent = error.message;
  } finally {
    busy = false;
    render({});
  }
}

for (const id of ["unlock", "permission", "setup", "refresh"]) element(id).onclick = () => run(id);
document.addEventListener("visibilitychange", () => { if (!document.hidden) run("refresh"); });
run("initialize");
