package me.rerere.rikkahub.data.dsh

import android.util.Log
import java.io.File

/**
 * 给依赖 @deepseek-ai 引擎包的插件补 stub 包。
 *
 * 为什么需要：市场的插件几乎都 import @deepseek-ai/cordis、@deepseek-ai/dsh-credentials 之类，
 * 而我们的 Node 宿主里没有这些包，插件在 import 阶段就 ERR_MODULE_NOT_FOUND，整个插件加载失败。
 *
 * 做法：扫描插件源码里的所有 @deepseek-ai/<名字> 引用（不只看 package.json），
 * 给每个缺失的名字写一个 Proxy stub 包，保证 import 能解析、调用不抛。
 */
object EngineStubs {
    private const val TAG = "DshEngineStubs"
    private val IMPORT_RE = Regex("@deepseek-ai/([a-zA-Z0-9._-]+)")

    /** 常见引擎包：即使源码里没扫到也先备好，避免动态 import 时缺包 */
    private val COMMON = listOf(
        "cordis", "cosmokit", "dsh-credentials", "dsh-client-ui-commands",
        "dsh-tools", "dsh-core", "dsh-host", "dsh-client", "dsh-plugin", "dsh-schema",
    )

    fun ensureForPlugin(pluginDir: File) {
        if (!pluginDir.isDirectory) return
        // ① 引擎包：扫描源码里 import 的 @deepseek-ai/<名字>
        val engine = LinkedHashSet<String>(COMMON)
        runCatching { scan(pluginDir, engine, 0) }
        var written = engine.count { writeStub(pluginDir, "@deepseek-ai/" + it) }

        // ② 普通 npm 依赖：npm install 没装成功的（如 zod），也补 stub，先让模块能加载
        val deps = runCatching { readDependencies(pluginDir) }.getOrDefault(emptyList())
        written += deps.count { dep ->
            val target = File(pluginDir, "node_modules/" + dep)
            if (target.exists()) false else writeStub(pluginDir, dep)
        }

        if (written > 0) Log.d(TAG, pluginDir.name + ": wrote " + written + " stubs")
    }

    /** 读 package.json 的 dependencies 键 */
    private fun readDependencies(pluginDir: File): List<String> {
        val pkg = File(pluginDir, "package.json")
        if (!pkg.exists()) return emptyList()
        val text = pkg.readText()
        val depsIdx = text.indexOf("\"dependencies\"")
        if (depsIdx < 0) return emptyList()
        val block = text.substring(depsIdx)
        val end = block.indexOf('}')
        if (end < 0) return emptyList()
        return Regex("\"([@a-zA-Z0-9._/-]+)\"\\s*:").findAll(block.substring(0, end))
            .map { it.groupValues[1] }
            .filter { it != "dependencies" }
            .toList()
    }

    fun ensureAll(pluginsRoot: File) {
        pluginsRoot.listFiles()?.filter { it.isDirectory }?.forEach { ensureForPlugin(it) }
    }

    private fun scan(dir: File, out: MutableSet<String>, depth: Int) {
        if (depth > 4) return
        dir.listFiles()?.forEach { f ->
            when {
                f.isDirectory && f.name != "node_modules" -> scan(f, out, depth + 1)
                f.isFile && (f.name.endsWith(".js") || f.name.endsWith(".mjs") ||
                    f.name.endsWith(".cjs") || f.name == "package.json") -> {
                    runCatching {
                        val text = f.readText()
                        IMPORT_RE.findAll(text).forEach { out.add(it.groupValues[1]) }
                    }
                }
            }
        }
    }

    private fun writeStub(pluginDir: File, fullName: String): Boolean {
        val name = fullName
        val dir = File(pluginDir, "node_modules/" + name)
        val pkg = File(dir, "package.json")
        val isUiCommands = fullName == "@deepseek-ai/dsh-client-ui-commands"
        // ui-commands 必须是真实现（回调宿主），旧版纯 Proxy stub 要强制覆盖
        if (pkg.exists() && !isUiCommands) return false
        if (pkg.exists() && isUiCommands) {
            File(dir, "index.mjs").delete()
            File(dir, "index.js").delete()
        }
        return runCatching {
            dir.mkdirs()
            pkg.writeText(
                "{\"name\":\"" + name + "\",\"version\":\"0.0.0-dshshim\",\"type\":\"commonjs\"," +
                    "\"main\":\"index.js\",\"module\":\"index.mjs\"," +
                    "\"exports\":{\".\":{\"import\":\"./index.mjs\",\"require\":\"./index.js\"},\"./package.json\":\"./package.json\"}}"
            )
            File(dir, "index.js").writeText(
                "const handler={get:(t,p)=>{if(p==='then')return undefined;if(p===Symbol.toPrimitive)return function(){return '';};if(p===Symbol.iterator)return undefined;" +
                    "if(p==='__esModule')return true;return proxy;},apply:()=>proxy,construct:()=>proxy};" +
                    "const proxy=new Proxy(function(){},handler);module.exports=proxy;"
            )
            if (name == "@deepseek-ai/dsh-client-ui-commands") {
                // 这个包不能是纯 Proxy：插件用它注册命令，必须真的回调到宿主
                File(dir, "index.mjs").writeText(
                    "function registerCommand(spec){try{globalThis.__dshCommandSink&&globalThis.__dshCommandSink(spec);}catch(e){}return function(){};}" +
                        "function registerCommands(list){(list||[]).forEach(registerCommand);return function(){};}" +
                        "function defineCommand(s){return s;}" +
                        "function useCommand(s){return s;}" +
                        "export {registerCommand,registerCommands,defineCommand,useCommand};" +
                        "export const register=registerCommand,commands={register:registerCommand,registerCommands};" +
                        "export default {registerCommand,registerCommands,defineCommand,useCommand};"
                )
                File(dir, "index.js").writeText(
                    "function registerCommand(spec){try{globalThis.__dshCommandSink&&globalThis.__dshCommandSink(spec);}catch(e){}return function(){};}" +
                        "module.exports={registerCommand,registerCommands:(l)=>{(l||[]).forEach(registerCommand);},defineCommand:(s)=>s,useCommand:(s)=>s};"
                )
                return@runCatching true
            }
            File(dir, "index.mjs").writeText(
                "const handler={get:(t,p)=>{if(p==='then')return undefined;if(p===Symbol.toPrimitive)return function(){return '';};if(p===Symbol.iterator)return undefined;" +
                    "if(p==='__esModule')return true;return proxy;},apply:()=>proxy,construct:()=>proxy};" +
                    "const proxy=new Proxy(function(){},handler);export default proxy;" +
                    "export const z=proxy,ZodError=proxy,ZodType=proxy,ZodObject=proxy,zod=proxy,Type=proxy,Core=proxy,Plugin=proxy," +
                    "Context=proxy,Service=proxy,Schema=proxy,computed=proxy,reactive=proxy," +
                    "effect=proxy,definePlugin=proxy,useCommand=proxy,useSlot=proxy,createHost=proxy," +
                    "Credentials=proxy,credentials=proxy,registerTool=proxy,defineTool=proxy;"
            )
            true
        }.getOrDefault(false)
    }
}
