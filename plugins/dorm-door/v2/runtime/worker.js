const type = "lock";

async function status(theme) {
  return {device: await ww.invoke("localDevice.state", {type}), theme};
}

async function onEvent({action, theme}) {
  if (action === "probe") return {ready: true};
  if (action === "initialize" || action === "refresh") return status(theme);
  if (action === "setup") return ww.invoke("localDevice.setup", {type});
  if (action === "permission") {
    const outcome = await ww.invoke("localDevice.permission", {type});
    return {...outcome, ...(await status(theme))};
  }
  if (action === "unlock") {
    const outcome = await ww.invoke("localDevice.run", {type, command: "unlock"});
    return {...outcome, ...(await status(theme))};
  }
  throw Error("未知操作");
}
