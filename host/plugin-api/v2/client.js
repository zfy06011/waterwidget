(() => {
  "use strict";
  const pending = new Map();
  let counter = 0;
  if (globalThis.wplugPort) {
    wplugPort.onmessage = ({data}) => {
      const reply = JSON.parse(data);
      const call = pending.get(reply.id);
      if (!call) return;
      pending.delete(reply.id);
      clearTimeout(call.timeout);
      if (reply.ok) call.resolve(reply.value);
      else call.reject(new Error(reply.error || "操作失败"));
    };
  }

  globalThis.WaterWidget = Object.freeze({
    run(action, payload = {}) {
      if (!globalThis.wplugPort) return Promise.reject(new Error("请从 WaterWidget 打开插件"));
      return new Promise((resolve, reject) => {
        const id = String(++counter);
        const timeout = setTimeout(() => {
          pending.delete(id);
          reject(new Error("插件操作超时"));
        }, 41000);
        pending.set(id, {resolve, reject, timeout});
        wplugPort.postMessage(JSON.stringify({id, action, payload}));
      });
    }
  });
})();
