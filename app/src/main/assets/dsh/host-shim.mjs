#!/usr/bin/env node
import { promises as fsp } from "node:fs";
/**
 * DSH Host Shim
 *
 * 把 DSH 插件（Node.js ESM 模块）跑起来，并把它们的能力桥接回 RikkaHub（Kotlin）。
 *
 * 插件契约（来自 fujiang-armor / dsh-our-free-model 实测）：
 *   export const name = "xxx";
 *   export const inject = ["tools", "systemPrompt"];
 *   export function apply(ctx, config) { ... }
 *
 * ctx 只用这 18 个接口，全部在这里实现：
 *   effect / get / inject / loader / slots / locale / interval / fiber
 *   emit / on / logger / systemPrompt / tools / llm
 *
 * 与宿主通信：stdin/stdout 行分隔 JSON（JSON-RPC 风格）。
 * Kotlin 侧发 {"id":1,"method":"...","params":{}}，本进程回 {"id":1,"result":...}。
 * 本进程主动发 {"event":"...","params":{}}，Kotlin 侧按需处理。
 */

import { readFileSync, existsSync, readdirSync, statSync } from "node:fs";
import { join, dirname, resolve, normalize } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import readline from "node:readline";

const __dirname = dirname(fileURLToPath(import.meta.url));

// ---------- 与宿主通信 ----------
const pending = new Map();
let rpcSeq = 1;

function sendLine(obj) {
  process.stdout.write(JSON.stringify(obj) + "\n");
}

/** 向宿主发请求，等它回 */
function hostCall(method, params) {
  const id = rpcSeq++;
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject });
    sendLine({ id, method, params });
    // 30 秒没回就当失败，避免插件永久挂起
    setTimeout(() => {
      if (pending.has(id)) {
        pending.delete(id);
        reject(new Error("host timeout: " + method));
      }
    }, 30000);
  });
}

/** 向宿主发事件（不需要回复） */
function hostEvent(event, params) {
  sendLine({ event, params });
}

// ---------- ctx 实现 ----------


/** 把插件给的相对路径规整到 /workspace 下，挡住 ../ 逃逸 */
function joinWorkspace(relPath) {
  const base = "/workspace";
  const rel = String(relPath ?? "").replace(/^\/+/, "");
  const full = normalize(join(base, rel));
  if (!full.startsWith(base)) return base;
  return full;
}

/**
 * 单个插件的上下文。
 * 每个插件拿到自己的 ctx，互不干扰；插件调用的宿主能力都通过 RPC 转发。
 */
/** 插件注册的 HTTP 路由表（path -> handler），由沙箱 net.fetch 代理调用 */
const httpRoutes = new Map();

async function dispatchHttp(method, path) {
  const clean = String(path || "").split("?")[0];
  const handler = httpRoutes.get(clean) ?? httpRoutes.get(clean.replace(/\/$/, ""));
  if (!handler) return { handled: false };
  let payload = null;
  let status = 200;
  const res = {
    status(c) { status = c; return res; },
    json(o) { payload = JSON.stringify(o); return res; },
    send(s) { payload = typeof s === "string" ? s : JSON.stringify(s); return res; },
    end() { return res; },
    setHeader() { return res; },
    header() { return res; },
  };
  const req = { method, url: clean, path: clean, query: {}, headers: {}, body: {} };
  const out = await handler(req, res);
  if (payload === null) {
    if (out !== undefined) payload = typeof out === "string" ? out : JSON.stringify(out);
    else payload = "{}";
  }
  return { handled: true, status, body: payload };
}

/** 万能可调用桩：任何未实现的宿主能力都返回它，避免插件整段崩掉 */
function makeLooseStub(name, depth) {
  depth = depth || 0;
  if (depth > 4) return function () {};
  const target = function () { return makeLooseStub(name, depth + 1); };
  return new Proxy(target, {
    get(t, prop) {
      if (prop === "then") return undefined;
      if (prop === "toString") return () => "[stub:" + name + "]";
      if (prop === "valueOf") return () => 0;
      if (prop === Symbol.toPrimitive) return () => "";
      if (!(prop in t)) t[prop] = makeLooseStub(name + "." + String(prop), depth + 1);
      return t[prop];
    },
    apply() { return makeLooseStub(name + "()", depth + 1); },
  });
}

function createContext(pluginId, pluginDir, manifest) {
  // effect: 注册清理函数。DSH 用它做生命周期，我们收集起来，卸载时统一调
  const effects = [];
  // interval: 定时器，同样收集
  const intervals = [];

  const ctx = {
    // 占位，下面 createContext 末尾会挂真实实现
    // 基础信息
    name: pluginId,
    fiber: { entry: { options: { id: pluginId } } },

    /** 注册清理回调（插件卸载时执行） */
    effect(fn) {
      if (typeof fn === "function") {
        const disposer = fn();
        if (typeof disposer === "function") effects.push(disposer);
        else effects.push(fn);
      }
      return () => {};
    },

    /** 取宿主服务。我们实现不了原版服务，返回 undefined 让插件走降级分支 */
    get(name) {
      return undefined;
    },

    /** 依赖注入。DSH 用它拿服务，我们直接同步回调，插件按"有就用、没有就降级"处理 */
    inject(deps, callback) {
      try {
        callback({ ...ctx, get: () => undefined });
      } catch (e) {
        console.error("[shim] inject callback failed:", e.message);
      }
      return () => {};
    },

    /** 插件加载器。我们只有加载器本身，不做热重载 */
    loader: {
      async load() { return null; },
      async unload() { return null; },
      list() { return []; },
    },

    /** 系统提示词注入 —— 桥接到 Kotlin 的 modeInjection */
    systemPrompt: {
      section(spec) {
        const entry = {
          pluginId,
          name: spec?.name ?? pluginId,
          order: spec?.order ?? 0,
          text: spec?.text ?? "",
        };
        // 通知宿主有新 section
        hostEvent("systemPrompt.section", entry);
        return () => {
          hostEvent("systemPrompt.section.remove", { pluginId, name: entry.name });
        };
      },
    },

    /** 斜杠命令注册 —— 桥接到 Kotlin 的输入框 / 菜单 */
    commands: {
      register(spec) {
        const name = (spec && (spec.name || spec.id)) || "";
        if (!name) return () => {};
        registeredCommands.set(name, { ...spec, pluginId });
        hostEvent("command.register", {
          pluginId,
          name,
          description: (spec && spec.description) || "",
          usage: (spec && spec.usage) || "",
        });
        return () => {
          registeredCommands.delete(name);
          hostEvent("command.unregister", { pluginId, name });
        };
      },
      list() { return [...registeredCommands.keys()]; },
    },

    /** 工具注册 —— 桥接到 Kotlin 的 ChatTool */
    tools: {
      register(tool) {
        if (!tool || !tool.name) return () => {};
        hostEvent("tools.register", {
          pluginId,
          name: tool.name,
          description: tool.description ?? "",
          parameters: tool.parameters ?? { type: "object", properties: {} },
        });
        // 记下来，宿主回调 execute 时用
        registeredTools.set(tool.name, tool);
        return () => {
          registeredTools.delete(tool.name);
          hostEvent("tools.unregister", { pluginId, name: tool.name });
        };
      },
    },

    /** UI 槽位 —— 桥接到 Kotlin 的 Compose 槽位 */
    slots: {
      register(spec, component) {
        hostEvent("slots.register", {
          pluginId,
          name: spec?.name ?? "",
          id: spec?.id ?? pluginId,
          order: spec?.order ?? 0,
        });
        return () => {};
      },
      inject(name, fn) {
        try { fn(); } catch (e) {
          console.error("[shim] slots.inject failed:", e.message);
        }
        return () => {};
      },
    },

    /** 多语言 */
    locale: {
      register() {},
      getLocale() { return "zh-CN"; },
      bind(k) { return k; },
    },

    /**
     * 子智能体注册表。
     *
     * DSH 的 agents 是「按角色注册 agent 定义」的服务，插件用它把自己的
     * 子智能体挂进来。我们只做登记和查询，真正的调度由宿主 UI 决定。
     */
    agents: {
      _registry: new Map(),
      register(spec) {
        const id = spec?.name ?? spec?.id ?? pluginId;
        ctx.agents._registry.set(id, spec);
        hostEvent("agents.register", { pluginId, id, name: spec?.name ?? id });
        return () => { ctx.agents._registry.delete(id); };
      },
      get(id) { return ctx.agents._registry.get(id); },
      list() { return Array.from(ctx.agents._registry.values()); },
    },

    /**
     * HTTP 路由注册。
     *
     * 插件靠它在宿主里挂自己的 web 接口（如分子查看器的 /workbench 路由）。
     * 我们的宿主没有内建 HTTP server，所以这里只登记路由表，
     * 并返回一个可用的 disposer —— 关键是让插件**不要因为 undefined 崩掉**。
     * 真正要访问时由 Kotlin 侧决定要不要起本地服务。
     */
    webServer: {
      _routes: [],
      register(spec) {
        const route = {
          kind: spec?.kind ?? "prefix",
          path: spec?.path ?? "/",
          pluginId,
        };
        ctx.webServer._routes.push(route);
        hostEvent("webServer.register", route);
        return () => {
          const i = ctx.webServer._routes.indexOf(route);
          if (i >= 0) ctx.webServer._routes.splice(i, 1);
        };
      },
      list() { return ctx.webServer._routes.slice(); },
    },

    /**
     * 连接认证。
     *
     * 插件用 requestRejection(request) 判断这个 HTTP 请求该不该拒绝。
     * 我们没有真实的连接上下文，一律返回 undefined（= 不拒绝），
     * 让插件的处理流程继续往下走。
     */
    connection: {
      requestRejection(_request) { return undefined; },
      get isAuthenticated() { return false; },
    },

    /** 当前工作目录（沙箱内路径） */
    get workingDirectory() { return "/workspace"; },

    /**
     * 沙箱策略。
     *
     * 插件用它的 canRead/canWrite 判断能不能碰某个路径。
     * 我们放在 PRoot 里跑，天然隔离，所以一律放行 /workspace 下的路径。
     */
    sandboxPolicy: {
      canRead(p) { return typeof p === "string" && (p.startsWith("/workspace") || p.startsWith("/tmp")); },
      canWrite(p) { return typeof p === "string" && (p.startsWith("/workspace") || p.startsWith("/tmp")); },
      get mode() { return "workspace-write"; },
    },

    /**
     * 工作区文件访问。
     *
     * 插件用它列目录、读文件。转成 RPC 让 Kotlin 侧用 Java IO 实现，
     * 避免在 Node 里再走一遍 PRoot 的文件系统调用。
     */
    workspaceFiles: {
      // PRoot 里 /workspace 就是工作区真实挂载点，直接用 node:fs 读写，
      // 不走 RPC —— 少一次跨进程往返，也不会因为 Kotlin 侧没实现而挂住。
      async list(relPath) {
        try {
          const p = joinWorkspace(relPath);
          return await fsp.readdir(p);
        } catch (e) { return []; }
      },
      async read(relPath) {
        try {
          const p = joinWorkspace(relPath);
          return await fsp.readFile(p, "utf8");
        } catch (e) { return null; }
      },
      async exists(relPath) {
        try {
          const p = joinWorkspace(relPath);
          await fsp.access(p);
          return true;
        } catch (e) { return false; }
      },
    },

    /** 定时器 */
    interval(fn, ms) {
      const h = setInterval(() => {
        try { fn(); } catch (e) { console.error("[shim] interval failed:", e.message); }
      }, ms);
      intervals.push(h);
      return () => clearInterval(h);
    },

    /** 事件 */
    emit(event, payload) { hostEvent("plugin.emit", { pluginId, event, payload }); },
    on(event, handler) {
      const key = pluginId + ":" + event;
      if (!listeners.has(key)) listeners.set(key, []);
      listeners.get(key).push(handler);
      return () => {
        const arr = listeners.get(key) ?? [];
        const i = arr.indexOf(handler);
        if (i >= 0) arr.splice(i, 1);
      };
    },

    /** 日志 */
    // ctx.logger 在真宿主里是可调用对象（ctx.logger(...)），也是 namespaced logger；
    // 这里做成 callable + 方法，两种用法都不崩。
    logger: (function () {
      const L = function () {
        try { console.error.apply(console, ["[plugin:" + pluginId + "]"].concat(Array.from(arguments))); } catch (e) {}
      };
      L.debug = (...a) => console.error("[debug]", ...a);
      L.info = (...a) => console.error("[info]", ...a);
      L.warn = (...a) => console.error("[warn]", ...a);
      L.error = (...a) => console.error("[error]", ...a);
      L.child = () => L;
      return L;
    })(),
    // host.plugin(name)：插件拿宿主服务（settings/llm/...）。未实现时给万能桩。
    plugin(name) {
      try {
        const k = String(name || "");
        if (k === "settings") return ctx.settings || makeLooseStub("settings", 0);
        if (k === "llm") return ctx.llm || makeLooseStub("llm", 0);
        if (k === "tools") return ctx.tools || makeLooseStub("tools", 0);
        if (k === "systemPrompt") return ctx.systemPrompt || makeLooseStub("systemPrompt", 0);
        return makeLooseStub(k, 0);
      } catch (e) { return makeLooseStub(String(name), 0); }
    },
    get host() { return this; },

    /** 插件 HTTP 路由：ctx.webServer.register({ kind, path, handler }) */
    webServer: {
      register(spec) {
        const p = spec?.path ?? spec?.pattern ?? "";
        const h = spec?.handler ?? spec?.fn;
        if (p && typeof h === "function") httpRoutes.set(String(p), h);
        return () => httpRoutes.delete(String(p));
      },
      get(p, h) { return this.register({ path: p, handler: h }); },
      post(p, h) { return this.register({ path: p, handler: h }); },
      put(p, h) { return this.register({ path: p, handler: h }); },
      delete(p, h) { return this.register({ path: p, handler: h }); },
    },

    /** 自定义 LLM 提供商 —— 桥接到 Kotlin 的 Provider */
    llm: {
      registerAdapter(routes, adapter) {
        hostEvent("llm.registerAdapter", {
          pluginId,
          routes: Array.isArray(routes) ? routes : [routes],
          providerInfo: {
            name: adapter?.name ?? pluginId,
            baseUrl: adapter?.baseUrl ?? "",
          },
        });
        return () => {};
      },
      registerConfigurableProviders(list) {
        hostEvent("llm.registerConfigurableProviders", { pluginId, list });
        return () => {};
      },
      registerModelDiscovery(ns, fn) {
        discoveryFns.set(ns, fn);
        return () => { discoveryFns.delete(ns); };
      },
    },

    /** 内部：清理 */
    __dispose() {
      for (const h of intervals) clearInterval(h);
      intervals.length = 0;
      for (const fn of effects.reverse()) {
        try { fn(); } catch (e) { console.error("[shim] dispose failed:", e.message); }
      }
      effects.length = 0;
    },
  };

    try {
    globalThis.__dshCommandSink = function (spec) { return ctx.commands.register(spec); };
  } catch (e) {}

  return ctx;
}

// ---------- 全局注册表 ----------
const registeredTools = new Map();
const registeredCommands = new Map();   // toolName -> tool 定义
const listeners = new Map();          // "pluginId:event" -> [handler]
const discoveryFns = new Map();       // namespace -> fn
const loadedPlugins = new Map();      // pluginId -> { ctx, module, dir }

// ---------- 插件加载 ----------

/** 从插件目录读 manifest。DSH 用的文件名叫 dsh-plugin.json 或存 package.json 的 dsh 字段 */
function readManifest(dir) {
  const candidates = [
    join(dir, "catalog", "dsh-plugin.json"),
    join(dir, "dsh-plugin.json"),
    join(dir, "package.json"),
  ];
  for (const p of candidates) {
    if (!existsSync(p)) continue;
    try {
      const raw = JSON.parse(readFileSync(p, "utf8"));
      if (p.endsWith("package.json")) {
        if (raw.dsh) return { ...raw.dsh, entry: raw.main ?? "./index.js" };
        return null;
      }
      return raw;
    } catch (e) {
      console.error("[shim] manifest parse failed:", p, e.message);
    }
  }
  return null;
}

/**
 * 从模块解析错误里提取缺失的包名。
 *
 * Node 报错只有两种写法：
 *   Cannot find package 'zod' imported from ...
 *   Cannot find module 'lodash'
 * 相对路径和绝对路径不是包，过滤掉。返回去重后的包名列表，
 * 宿主拿它去 npm install，装完再重试加载。
 */
function extractMissingPackages(message) {
  const out = new Set();
  const patterns = [
    /Cannot find package '([^']+)'/g,
    /Cannot find module '([^']+)'/g,
  ];
  for (const re of patterns) {
    let m;
    while ((m = re.exec(message)) !== null) {
      const spec = m[1];
      if (!spec || spec.startsWith(".") || spec.startsWith("/") || spec.startsWith("file:")) continue;
      // 取包名：@scope/name/sub -> @scope/name；name/sub -> name
      const parts = spec.split("/");
      out.add(spec.startsWith("@") ? parts.slice(0, 2).join("/") : parts[0]);
    }
  }
  return [...out];
}

/** 加载单个插件 */
async function loadPlugin(dir, pluginId) {
  let manifest = readManifest(dir);

  // 兜底：目录里没有 package.json / cordis.patch.yml，但有入口文件，
  // 就自己造一个最小 manifest 当普通 cordis 插件加载。
  // 市场里有不少插件只发 index.js，硬要求 manifest 会把它们全判死。
  if (!manifest) {
    const candidates = [
      "./index.js", "./index.mjs", "./main.js", "./main.mjs",
      "./src/index.js", "./lib/index.js", "./lib/index.mjs",
      "./dist/index.js", "./dist/index.mjs", "./build/index.js",
    ].filter(Boolean);
    for (const rel of candidates) {
      if (existsSync(resolve(dir, rel))) {
        manifest = { entry: rel, config: {} };
        console.log("[shim] synthesized manifest for " + pluginId + " entry=" + rel);
        break;
      }
    }
  }

  if (!manifest) {
    return { ok: false, error: "no manifest found in " + dir };
  }

  const entryRel = manifest?.facets?.host?.entry ?? manifest?.entry ?? (manifest && (manifest.main || manifest.module)) ?? "./index.js";
  const entryPath = resolve(dir, entryRel);
  if (!existsSync(entryPath)) {
    // 兜底：manifest 里写的 entry 不存在时，扫一遍常见入口
    const entryCandidates = [
      manifest && manifest.main, manifest && manifest.module,
      "./index.js", "./index.mjs", "./main.js", "./main.mjs",
      "./src/index.js", "./lib/index.js", "./lib/index.mjs",
      "./dist/index.js", "./dist/index.mjs", "./build/index.js",
    ].filter(Boolean);
    for (const c of entryCandidates) {
      const p2 = resolve(dir, c);
      if (existsSync(p2)) {
        return { ok: true, entry: p2, dir: dir, manifest: manifest };
      }
    }
    return { ok: false, error: "entry not found: " + entryPath };
  }

  try {
    const mod = await import(pathToFileURL(entryPath).href);
    const ctx = createContext(pluginId, dir, manifest);
    const config = manifest?.config ?? {};

    if (typeof mod.apply === "function") {
      await mod.apply(ctx, config);
    }

    loadedPlugins.set(pluginId, { ctx, module: mod, dir });
    hostEvent("plugin.loaded", { pluginId, name: mod.name ?? pluginId, dir });
    return { ok: true, name: mod.name ?? pluginId };
  } catch (e) {
    const message = String((e && (e.stack ?? e.message)) || e);
    console.error("[shim] load failed:", entryPath, message);
    // 把缺失的 npm 包名一并回报，宿主装完依赖会自动重试
    const missingPackages = extractMissingPackages(message);
    if (missingPackages.length > 0) {
      console.log("[shim] missing packages for " + pluginId + ": " + missingPackages.join(", "));
    }
    return {
      ok: false,
      error: message.slice(0, 2000),
      missingPackages,
    };
  }
}

/** 卸载插件 */
function unloadPlugin(pluginId) {
  const rec = loadedPlugins.get(pluginId);
  if (!rec) return { ok: false, error: "not loaded" };
  try {
    rec.ctx.__dispose();
    loadedPlugins.delete(pluginId);
    hostEvent("plugin.unloaded", { pluginId });
    return { ok: true };
  } catch (e) {
    return { ok: false, error: e.message };
  }
}

// ---------- 主循环 ----------

const rl = readline.createInterface({ input: process.stdin });

rl.on("line", async (line) => {
  if (!line.trim()) return;
  let msg;
  try { msg = JSON.parse(line); } catch { return; }

  // 宿主的回包
  if (msg.id !== undefined && pending.has(msg.id) && !msg.method) {
    const p = pending.get(msg.id);
    pending.delete(msg.id);
    if (msg.error) p.reject(new Error(msg.error));
    else p.resolve(msg.result);
    return;
  }

  // 宿主发来的请求
  const { id, method, params = {} } = msg;
  const reply = (result) => id !== undefined && sendLine({ id, result });
  const fail = (e) => id !== undefined && sendLine({ id, error: String(e?.message ?? e) });

  try {
    switch (method) {
      case "ping":
        reply({ ok: true, pid: process.pid, node: process.version });
        break;

      case "scan":
        reply({ plugins: [...loadedPlugins.keys()] });
        break;

      case "load":
        reply(await loadPlugin(params.dir, params.id));
        break;

      case "unload":
        reply(unloadPlugin(params.id));
        break;

      case "tool.execute": {
        const tool = registeredTools.get(params.name);
        if (!tool) { reply({ ok: false, error: "tool not found: " + params.name }); break; }
        const out = await tool.execute(params.args ?? {});
        let text;
        if (typeof out === "string") text = out;
        else if (tool.output?.render) {
          const rendered = tool.output.render(params.args ?? {}, out);
          text = (rendered ?? []).map((b) => (b?.type === "text" ? b.text : "")).join("\n");
        } else text = JSON.stringify(out);
        reply({ ok: true, text });
        break;
      }

      case "command.run": {
        const cmd = registeredCommands.get(params.name);
        if (!cmd) { reply({ ok: false, error: "command not found: " + params.name }); break; }
        const argText = params.args ?? "";
        const out = await cmd.run({ args: argText, text: argText, raw: argText });
        let text;
        if (typeof out === "string") text = out;
        else if (out === undefined || out === null) text = "";
        else text = JSON.stringify(out);
        reply({ ok: true, text });
        break;
      }

      case "model.discover": {
        const fn = discoveryFns.get(params.ns);
        if (!fn) { reply({ ok: false, error: "no discovery fn" }); break; }
        reply({ ok: true, models: await fn() });
        break;
      }

      case "http.dispatch": {
        reply(await dispatchHttp(params.method ?? "GET", params.path ?? "/"));
        break;
      }

      case "shutdown":
        reply({ ok: true });
        for (const pid of [...loadedPlugins.keys()]) unloadPlugin(pid);
        setTimeout(() => process.exit(0), 100);
        break;

      default:
        reply({ ok: false, error: "unknown method: " + method });
    }
  } catch (e) {
    fail(e);
  }
});

process.on("SIGTERM", () => { for (const p of loadedPlugins.keys()) unloadPlugin(p); process.exit(0); });
process.on("uncaughtException", (e) => console.error("[shim] uncaught:", e));
process.on("unhandledRejection", (e) => console.error("[shim] unhandled:", e));

// 启动握手
hostEvent("shim.ready", { node: process.version, platform: process.platform, arch: process.arch });
console.error("[shim] ready, node " + process.version);