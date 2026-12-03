const type = "flow";
const job = "dailyPoints";
const widgetState = {idle: "待机", starting: "正在启动", running: "正在取水", stopping: "正在停止并核对账单"};

async function status(theme) {
  return {device: await ww.invoke("localDevice.state", {type}), theme};
}

async function onEvent({action, page, theme, payload = {}}) {
  if (action === "probe") return {ready: true};
  if (action === "initialize" || action === "refresh") return {page, ...await status(theme)};
  if (action === "renderWaterStatus") {
    const device = await ww.invoke("localDevice.state", {type});
    return {text: device.state === "idle" && !device.ready ? "请先配置出水设备" :
      widgetState[device.state] || "请刷新取水状态"};
  }
  if (action === "runDailyPoints" || action === "runPoints") return ww.invoke("localTask.run");
  if (action === "readTask") return ww.invoke("localTask.status");
  if (action === "risk") return ww.invoke("localTask.authorize");
  if (action === "readSchedule") return ww.invoke("schedule.state", {job});
  if (action === "alarmPermission") return ww.invoke("schedule.permission", {job});
  if (action === "scheduleOff") return ww.invoke("schedule.disable", {job});
  if (action === "scheduleOn") {
    if (!Number.isInteger(payload.minute) || payload.minute < 0 || payload.minute >= 1440) throw Error("请选择有效时间");
    return ww.invoke("schedule.set", {job, minute: payload.minute});
  }
  if (action === "setup") return ww.invoke("localDevice.setup", {type});
  if (action === "start" || action === "stop") {
    const outcome = await ww.invoke("localDevice.run", {type, command: action});
    return {...outcome, ...(await status(theme))};
  }
  throw Error("未知操作");
}
