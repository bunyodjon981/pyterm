package com.example.core

import android.content.Context
import okhttp3.OkHttpClient

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val httpClient: OkHttpClient = TerminalEngine.buildDefaultHttpClient()
    val workspaceManager: WorkspaceManager = WorkspaceManager(appContext)
    val pythonEngine: PythonEngine = PythonEngine(appContext, workspaceManager)
    val pyPiInstaller: PyPiInstaller = PyPiInstaller(
        context = appContext,
        httpClient = httpClient,
        workspaceManager = workspaceManager,
        pythonEngine = pythonEngine,
    )
    val jobRegistry: BackgroundJobRegistry = BackgroundJobRegistry(appContext)
    val terminalEngine: TerminalEngine = TerminalEngine(
        context = appContext,
        workspaceManager = workspaceManager,
        pythonEngine = pythonEngine,
        pyPiInstaller = pyPiInstaller,
        jobRegistry = jobRegistry,
        httpClient = httpClient,
    )
    val firebaseRepository: FirebaseRepository = FirebaseRepository(appContext)
    val premiumManager: PremiumManager = PremiumManager(appContext)
    val localNotifier: LocalNotifier = LocalNotifier(appContext)
    val pyPiPublisher: PyPiPublisher = PyPiPublisher(
        context = appContext,
        httpClient = httpClient,
        workspaceManager = workspaceManager,
    )
    val smtpOtpManager: SmtpOtpManager = SmtpOtpManager(
        context = appContext,
        workspaceManager = workspaceManager,
        httpClient = httpClient,
    )
}
