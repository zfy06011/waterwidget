const assert = require("node:assert/strict");
const {readFileSync} = require("node:fs");
const {join} = require("node:path");
const {test} = require("node:test");
const {createContext, runInContext} = require("node:vm");

const pluginDirectories = {flow: "huilife", lock: "dorm-door"};

function worker(name, response) {
  const source = readFileSync(process.env[name.toUpperCase() + "_WORKER"] ||
    join(__dirname, "../../../plugins", pluginDirectories[name], "v2/runtime/worker.js"), "utf8");
  const calls = [];
  const context = createContext({
    ww: {async invoke(method, params) {
      calls.push(JSON.parse(JSON.stringify({method, ...params})));
      return response(method, params);
    }}
  });
  runInContext(source, context);
  return {
    calls,
    async run(action, payload = {}) {
      return JSON.parse(JSON.stringify(await context.onEvent({action, payload, theme: "dark"})));
    }
  };
}

test("flow routes to generic start and stop operations and queries state", async () => {
  let state = "idle";
  const h = worker("flow", (method, params) => {
    if (method === "localDevice.state") return {ready: true, state};
    if (method === "localDevice.run") {
      state = params.command === "start" ? "starting" : "stopping";
      return {status: "submitted"};
    }
    return {status: "opened"};
  });
  assert.equal((await h.run("probe")).ready, true);
  assert.equal(h.calls.length, 0);
  assert.equal((await h.run("initialize")).device.state, "idle");
  assert.equal((await h.run("start")).device.state, "starting");
  assert.equal((await h.run("stop")).device.state, "stopping");
  assert.equal((await h.run("setup")).status, "opened");
  assert.deepEqual(h.calls.filter(call => call.method === "localDevice.run"), [
    {method: "localDevice.run", type: "flow", command: "start"},
    {method: "localDevice.run", type: "flow", command: "stop"}
  ]);
});

test("lock uses bound-device permission and does not report an unconfirmed result as open", async () => {
  const h = worker("lock", method => {
    if (method === "localDevice.state") return {ready: true, bound: true, receipt: "unconfirmed"};
    if (method === "localDevice.permission") return {status: "granted"};
    return {status: "unconfirmed"};
  });
  assert.equal((await h.run("permission")).status, "granted");
  const outcome = await h.run("unlock", {address: "ignored", credential: "ignored"});
  assert.equal(outcome.status, "unconfirmed");
  assert.equal(outcome.device.receipt, "unconfirmed");
  assert.deepEqual(h.calls.find(call => call.method === "localDevice.run"),
    {method: "localDevice.run", type: "lock", command: "unlock"});
});

test("neither worker supports raw device writes or another device kind", async () => {
  const flow = worker("flow", () => { throw Error("unexpected host call"); });
  const lock = worker("lock", () => { throw Error("unexpected host call"); });
  await assert.rejects(flow.run("unlock"), /未知操作/);
  await assert.rejects(lock.run("start"), /未知操作/);
  await assert.rejects(lock.run("sendRaw"), /未知操作/);
  assert.equal(flow.calls.length + lock.calls.length, 0);
});
