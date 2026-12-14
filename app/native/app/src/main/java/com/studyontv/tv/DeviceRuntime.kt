package com.studyontv.tv

import android.content.Context
import android.os.SystemClock

object DeviceRuntime {
    private var server: LanServer? = null
    lateinit var store: LocalStore
        private set
    lateinit var appContext: Context
        private set
    lateinit var learning: LearningEngine
        private set

    @Synchronized
    fun ensure(context: Context) {
        if (server != null) return
        val t0 = SystemClock.elapsedRealtime()
        val app = context.applicationContext
        appContext = app
        Diag.installCrashHandler()
        CrashDetector.install(app)   // 在 Diag handler 之后安装，确保我们的 handler 在最外层
        Diag.info("App", "start version=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) sdk=${android.os.Build.VERSION.SDK_INT} model=${android.os.Build.MODEL}")
        // 要在 GateService.onCreate 之前读：用未清除的「服务在跑」标记判断上一个进程是不是被系统清理（#120）
        ProcessHealth.noteProcessStart(app)
        (app as android.app.Application).registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: android.app.Activity) {
                Foreground.resumeOwn(activity)
                GateService.onOwnActivityResumed()
                DebugCaptureOverlay.attachToActivity(activity)
            }
            override fun onActivityPaused(activity: android.app.Activity) { Foreground.pauseOwn(activity) }
            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) = Unit
            override fun onActivityStarted(activity: android.app.Activity) = Unit
            override fun onActivityStopped(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
        val tStore = SystemClock.elapsedRealtime()
        store = LocalStore(app)
        val storeMs = SystemClock.elapsedRealtime() - tStore

        val tSeed = SystemClock.elapsedRealtime()
        SeedAssets.ensureQuestions(app, store)
        val seedMs = SystemClock.elapsedRealtime() - tSeed

        val tEngine = SystemClock.elapsedRealtime()
        learning = LearningEngine(store)
        LearningNavigation.start(learning)
        val engineMs = SystemClock.elapsedRealtime() - tEngine

        val tServer = SystemClock.elapsedRealtime()
        server = LanServer(app, store, app.assets).also {
            it.start()
            Prefs.setLocalPort(app, it.boundPort)
        }
        WebShell.PrefsHolder.baseUrl = Prefs.localBase(app)
        val serverMs = SystemClock.elapsedRealtime() - tServer
        val totalMs = SystemClock.elapsedRealtime() - t0
        Diag.info("Startup", "runtime=${totalMs}ms store=${storeMs}ms seed=${seedMs}ms engine=${engineMs}ms server=${serverMs}ms")

        // 将不阻塞首屏呈现的自愈、批改恢复与诊断上报移出冷启动主线程
        Thread({
            val bgStart = SystemClock.elapsedRealtime()
            runCatching {
                Diag.uploadPendingCrash(
                    context = app,
                    endpoint = Prefs.crashEndpoint(app),
                    token = Prefs.crashToken(app)
                )
            }
            runCatching {
                GuardSync.ensure(app)
                GuardSync.heal(app)
            }
            runCatching {
                if (GradingService.settings(store).optString("mode") == "ai") {
                    val pending = store.reviews("pending")
                    for (i in 0 until pending.length()) {
                        GradingService.enqueue(store, learning, pending.getJSONObject(i).getString("id"))
                    }
                }
            }
            runCatching { Diag.uploadRuntimeLogsIfDue(app) }
            val bgMs = SystemClock.elapsedRealtime() - bgStart
            Diag.info("Startup", "postInit=${bgMs}ms")
        }, "sotv-post-init").apply {
            isDaemon = true
            start()
        }
    }

    fun connection(context: Context): org.json.JSONObject {
        ensure(context)
        return org.json.JSONObject().put("ip", server?.localIp() ?: "")
            .put("port", Prefs.localPort(context)).put("token", store.adminToken())
    }
}
