"use strict";
const element = id => document.getElementById(id);
let challenge = "";
let submittedPhone = "";
let busy = false;
const input = id => element(id).value.trim();

function updateSession(signedIn) {
  element("session").textContent = signedIn ? "已登录" : "未登录";
  element("account").hidden = signedIn;
  element("logout").hidden = !signedIn;
  for (const id of ["ordersPanel", "rechargePanel", "cashierPanel"]) element(id).hidden = !signedIn;
}

async function operation(action, payload, apply = () => {}) {
  if (busy) return;
  busy = true;
  const controls = () => [...document.querySelectorAll("button")];
  controls().forEach(button => button.disabled = true);
  element("message").textContent = "正在处理…";
  try {
    const result = await WaterWidget.run(action, payload);
    if (typeof result.signedIn === "boolean") updateSession(result.signedIn);
    apply(result);
    element("message").textContent = result.message || "";
  } catch (error) {
    element("message").textContent = error.message;
  } finally {
    busy = false;
    controls().forEach(button => button.disabled = false);
  }
}

element("send").onclick = () => {
  submittedPhone = input("phone");
  challenge = "";
  operation("send", {phone: submittedPhone}, result => { challenge = result.challenge || ""; });
};
element("login").onclick = () => {
  if (input("phone") !== submittedPhone || !challenge) {
    element("message").textContent = "请先为当前手机号获取验证码。";
    return;
  }
  const code = input("code");
  element("code").value = "";
  operation("login", {phone: submittedPhone, code, challenge}, result => {
    if (result.signedIn) { challenge = ""; element("phone").value = ""; }
  });
};
element("logout").onclick = () => operation("logout", {}, () => { element("detail").hidden = true; });
element("scan").onclick = () => operation("scan", {}, result => {
  if (result.deviceCode) element("deviceCode").value = result.deviceCode;
});
element("lookup").onclick = () => {
  element("detail").hidden = true;
  operation("device", {deviceCode: input("deviceCode")}, result => {
    if (!result.device) return;
    element("deviceName").textContent = result.device.name || result.device.code;
    element("deviceLocation").textContent = result.device.location;
    element("detail").hidden = false;
  });
};
function button(title, listener) {
  const control = document.createElement("button");
  control.textContent = title;
  control.onclick = listener;
  return control;
}

function checkout(result) {
  const order = result.order;
  element("pendingOrder").textContent = order ? `${order.no || "订单号待核对"} · ${order.amount}` : "";
  element("payMethods").replaceChildren(...(result.methods || []).map(method =>
    button(method.title, () => operation("pay", {method: method.id}, checkout))
  ));
}

element("loadModes").onclick = () => {
  element("modes").replaceChildren();
  const deviceCode = input("deviceCode");
  operation("modes", {deviceCode}, result => {
    element("modes").replaceChildren(...(result.modes || []).map(mode =>
      button(`${mode.label} · ${mode.price}`, () => {
        if (input("deviceCode") !== deviceCode) {
          element("message").textContent = "设备编号已改变，请刷新计费模式。";
          return;
        }
        operation("start", {deviceCode, optionId: mode.id, amountMinor: mode.minor}, checkout);
      })
    ));
  });
};

element("loadOrders").onclick = () => {
  element("orders").replaceChildren();
  operation("orders", {}, result => {
    const labels = {pause: "暂停／继续", stop: "结束", cancel: "取消订单"};
    element("orders").replaceChildren(...(result.orders || []).map(order => {
      const row = document.createElement("article");
      const label = document.createElement("p");
      label.textContent = `${order.label} · ${order.no} · ${order.status}`;
      row.append(label);
      for (const action of order.controls) row.append(button(labels[action], () => {
        operation(action, {orderNo: order.no}, () => { element("orders").replaceChildren(); });
      }));
      return row;
    }));
  });
};

element("loadRecharge").onclick = () => {
  element("rechargeOptions").replaceChildren();
  operation("rechargeOptions", {}, result => {
    element("rechargeOptions").replaceChildren(...(result.options || []).map(option =>
      button(`${option.label} · 应付 ${option.price}`, () =>
        operation("createRecharge", {optionId: option.id, amountMinor: option.minor}, checkout))
    ));
  });
};
element("queryPayment").onclick = () => operation("cashier", {}, checkout);
element("clearJournal").onclick = () => operation("clearJournal", {}, checkout);

operation("initialize", {}, result => {
  document.documentElement.dataset.theme = result.theme === "dark" ? "dark" : "light";
  if (result.page === "device" && result.signedIn) element("deviceCode").focus();
  if (result.page === "recharge") element("rechargePanel").scrollIntoView();
  if (result.page === "orders") element("ordersPanel").scrollIntoView();
});
