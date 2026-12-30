package com.example.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PyTermApplication
import com.example.core.Announcement
import com.example.core.AuthHelper
import com.example.core.EmailVerifyResult
import com.example.core.LocalEmailSession
import com.example.core.OverlayScreen
import com.example.core.PremiumStatus
import com.example.core.PublishResult
import com.example.core.PublishedPackage
import com.example.core.SmtpConfig
import com.example.core.UserAccount
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class CloudUiState(
    val authInitialized: Boolean = false,
    val isSigningIn: Boolean = false,
    val authError: String? = null,
    val authConfigError: Boolean = false,
    val currentUser: FirebaseUser? = null,
    val localEmailSession: LocalEmailSession? = null,
    val isSendingOtp: Boolean = false,
    val isVerifyingOtp: Boolean = false,
    val otpSentToEmail: String? = null,
    val otpCooldownSeconds: Int = 0,
    val smtpConfigured: Boolean = false,
    val otpBackendConfigured: Boolean = false,
    val userAccount: UserAccount? = null,
    val isAdmin: Boolean = false,
    val overlayScreen: OverlayScreen = OverlayScreen.NONE,
    val announcements: List<Announcement> = emptyList(),
    val latestAnnouncementBanner: Announcement? = null,
    val allUsers: List<UserAccount> = emptyList(),
    val allPackages: List<PublishedPackage> = emptyList(),
    val toastMessage: String? = null,
) {
    val isSignedIn: Boolean
        get() = currentUser != null || localEmailSession != null

    val isGoogleSignedIn: Boolean
        get() = currentUser != null

    val activeDisplayName: String
        get() = when {
            currentUser != null -> userAccount?.displayName?.ifBlank { currentUser.displayName.orEmpty() }
                ?.ifBlank { currentUser.email.orEmpty().substringBefore('@') }
                ?: "Foydalanuvchi"
            localEmailSession != null -> localEmailSession.email.substringBefore('@')
            else -> "Foydalanuvchi"
        }

    val activeEmail: String
        get() = currentUser?.email ?: localEmailSession?.email.orEmpty()

    val activeUid: String
        get() = currentUser?.uid ?: localEmailSession?.let { "email:${it.email}" }.orEmpty()
}

class CloudViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as PyTermApplication).container
    private val repo = container.firebaseRepository
    val premiumManager = container.premiumManager
    val pyPiPublisher = container.pyPiPublisher
    val smtpOtpManager = container.smtpOtpManager
    private val notifier = container.localNotifier
    private val workspace = container.workspaceManager

    private val _state = MutableStateFlow(
        CloudUiState(
            localEmailSession = smtpOtpManager.loadSession(),
            smtpConfigured = smtpOtpManager.loadConfig().isConfigured,
            otpBackendConfigured = smtpOtpManager.isBackendConfigured,
        ),
    )
    val state: StateFlow<CloudUiState> = _state.asStateFlow()

    val premiumStatus: StateFlow<PremiumStatus> = premiumManager.status

    private var userDocJob: Job? = null
    private var announcementsJob: Job? = null
    private var adminUsersJob: Job? = null
    private var adminPackagesJob: Job? = null
    private var otpCooldownJob: Job? = null
    private var lastKnownAnnouncementId: String? = null
    private var initialAnnouncementLoadDone = false

    private val authListener = FirebaseAuth.AuthStateListener { auth ->
        val user = auth.currentUser
        val prevUid = _state.value.currentUser?.uid
        val isAdmin = AuthHelper.isVerifiedAdmin(user)
        _state.update {
            it.copy(
                authInitialized = true,
                currentUser = user,
                isAdmin = isAdmin,
                authError = null,
            )
        }
        if (user == null) {
            cancelListeners()
            premiumManager.clearSession()
            _state.update {
                it.copy(
                    userAccount = null,
                    overlayScreen = OverlayScreen.NONE,
                    announcements = emptyList(),
                    latestAnnouncementBanner = null,
                    allUsers = emptyList(),
                    allPackages = emptyList(),
                )
            }
        } else if (user.uid != prevUid) {
            // Clear local email session when upgrading to verified Google Sign-In
            smtpOtpManager.clearSession()
            _state.update { it.copy(localEmailSession = null, otpSentToEmail = null) }
            startUserSession(user, isAdmin)
        }
    }

    init {
        Firebase.auth.addAuthStateListener(authListener)
        val existing = Firebase.auth.currentUser
        if (existing != null) {
            _state.update {
                it.copy(
                    authInitialized = true,
                    currentUser = existing,
                    localEmailSession = null,
                    isAdmin = AuthHelper.isVerifiedAdmin(existing),
                )
            }
            startUserSession(existing, AuthHelper.isVerifiedAdmin(existing))
        }
    }

    fun tryAutoSignIn(context: Context) {
        if (Firebase.auth.currentUser != null || _state.value.localEmailSession != null) return
        viewModelScope.launch {
            AuthHelper.attemptAutoSignIn(context)
        }
    }

    fun signInWithGoogle(context: Context) {
        if (_state.value.isSigningIn) return
        _state.update { it.copy(isSigningIn = true, authError = null, authConfigError = false) }
        viewModelScope.launch {
            AuthHelper.onGoogleSignInClicked(context)
                .onSuccess {
                    _state.update { st -> st.copy(isSigningIn = false, authError = null, authConfigError = false) }
                }
                .onFailure { err ->
                    val isConfigErr = (err as? AuthHelper.AuthConfigException)?.isConfigError == true
                    _state.update { st ->
                        st.copy(
                            isSigningIn = false,
                            authError = err.message,
                            authConfigError = isConfigErr,
                        )
                    }
                }
        }
    }

    fun dismissAuthConfigError() {
        _state.update { it.copy(authConfigError = false) }
    }

    fun refreshSmtpState() {
        _state.update { it.copy(smtpConfigured = smtpOtpManager.loadConfig().isConfigured) }
    }

    fun loadSmtpConfig(): SmtpConfig = smtpOtpManager.loadConfig()

    fun saveSmtpConfig(config: SmtpConfig) {
        smtpOtpManager.saveConfig(config)
            .onSuccess {
                refreshSmtpState()
                _state.update { it.copy(authError = null) }
                showToast("SMTP sozlamalari saqlandi (workspace/smtp/smtp)")
            }
            .onFailure { err ->
                _state.update { it.copy(authError = err.message) }
            }
    }

    fun sendEmailOtp(email: String) {
        if (_state.value.isSendingOtp) return
        _state.update { it.copy(isSendingOtp = true, authError = null) }
        viewModelScope.launch {
            smtpOtpManager.sendVerificationCode(email)
                .onSuccess {
                    _state.update {
                        it.copy(
                            isSendingOtp = false,
                            otpSentToEmail = email.trim().lowercase(),
                            authError = null,
                        )
                    }
                    startOtpCooldown()
                    showToast("6 xonali kod email manzilingizga yuborildi!")
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isSendingOtp = false,
                            authError = err.message ?: "Kod yuborilmadi",
                            smtpConfigured = smtpOtpManager.loadConfig().isConfigured,
                        )
                    }
                }
        }
    }

    fun verifyEmailOtp(email: String, code: String) {
        if (_state.value.isVerifyingOtp) return
        _state.update { it.copy(isVerifyingOtp = true, authError = null) }
        viewModelScope.launch {
            smtpOtpManager.verifyCodeAndSignIn(email, code)
                .onSuccess { res ->
                    when (res) {
                        is EmailVerifyResult.CloudAuthenticated -> {
                            _state.update {
                                it.copy(
                                    isVerifyingOtp = false,
                                    otpSentToEmail = null,
                                    authError = null,
                                )
                            }
                            showToast("Email tasdiqlandi va Firebase’ga saqlandi: ${res.user.email.orEmpty()}")
                        }
                        is EmailVerifyResult.LocalVerified -> {
                            _state.update {
                                it.copy(
                                    isVerifyingOtp = false,
                                    localEmailSession = res.session,
                                    otpSentToEmail = null,
                                    authError = null,
                                    isAdmin = false,
                                )
                            }
                            showToast("Email tasdiqlandi: ${res.session.email}")
                        }
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isVerifyingOtp = false,
                            authError = err.message ?: "Kod noto‘g‘ri",
                        )
                    }
                }
        }
    }

    fun resetEmailOtpStep() {
        smtpOtpManager.clearPendingOtp()
        _state.update { it.copy(otpSentToEmail = null, authError = null) }
    }

    private fun startOtpCooldown() {
        otpCooldownJob?.cancel()
        otpCooldownJob = viewModelScope.launch {
            for (sec in 60 downTo 0) {
                _state.update { it.copy(otpCooldownSeconds = sec) }
                if (sec > 0) delay(1000L)
            }
        }
    }

    fun signOut(context: Context) {
        cancelListeners()
        premiumManager.clearSession()
        smtpOtpManager.clearSession()
        viewModelScope.launch {
            AuthHelper.signOut(context)
            _state.update {
                it.copy(
                    currentUser = null,
                    localEmailSession = null,
                    otpSentToEmail = null,
                    userAccount = null,
                    isAdmin = false,
                    overlayScreen = OverlayScreen.NONE,
                    allUsers = emptyList(),
                    allPackages = emptyList(),
                    announcements = emptyList(),
                    latestAnnouncementBanner = null,
                )
            }
        }
    }

    fun openOverlay(screen: OverlayScreen) {
        if (_state.value.currentUser == null) {
            showToast("Bulut funksiyalari, Premium va Admin uchun Google orqali kiring")
            return
        }
        if (screen == OverlayScreen.LIBRARY_CREATOR && !premiumStatus.value.active) {
            _state.update {
                it.copy(
                    overlayScreen = OverlayScreen.PREMIUM,
                    toastMessage = "Kutubxona yaratish uchun Premium tarif kerak!",
                )
            }
            return
        }
        if (screen == OverlayScreen.ADMIN_PANEL && !_state.value.isAdmin) {
            _state.update { it.copy(toastMessage = "Admin huquqi yo‘q") }
            return
        }
        _state.update { it.copy(overlayScreen = screen) }
    }

    fun closeOverlay() {
        _state.update { it.copy(overlayScreen = OverlayScreen.NONE) }
    }

    fun dismissAnnouncementBanner() {
        _state.update { it.copy(latestAnnouncementBanner = null) }
    }

    fun showToast(message: String) {
        _state.update { it.copy(toastMessage = message) }
    }

    fun clearToast() {
        _state.update { it.copy(toastMessage = null) }
    }

    fun getTokenFile(): File = workspace.ensureTokenFile()

    fun getSmtpFile(): File = workspace.ensureSmtpFiles()

    fun recordPublishedPackage(result: PublishResult, summary: String) {
        val uid = _state.value.currentUser?.uid ?: return
        viewModelScope.launch {
            repo.recordPublishedPackage(uid, result, summary)
                .onFailure { err ->
                    showToast("Bulut tarixiga yozilmadi: ${err.message}")
                }
        }
    }

    fun grantOrRevokePremium(
        targetUid: String,
        active: Boolean,
        unlimited: Boolean,
        expiresAtMs: Long,
        planLabel: String,
    ) {
        viewModelScope.launch {
            repo.grantOrRevokePremium(targetUid, active, unlimited, expiresAtMs, planLabel)
                .onSuccess {
                    showToast(if (active) "Premium berildi ($planLabel)" else "Foydalanuvchi Bepul tarifga tushirildi")
                }
                .onFailure { err ->
                    showToast("Xatolik: ${err.message}")
                }
        }
    }

    fun publishAnnouncement(title: String, body: String) {
        val user = _state.value.currentUser ?: return
        viewModelScope.launch {
            repo.publishAnnouncement(user, title, body)
                .onSuccess {
                    showToast("Xabar barcha foydalanuvchilarga yuborildi!")
                }
                .onFailure { err ->
                    showToast("Xabar yuborilmadi: ${err.message}")
                }
        }
    }

    private fun startUserSession(user: FirebaseUser, isAdmin: Boolean) {
        cancelListeners()
        val uid = user.uid
        if (uid.isBlank()) return

        initialAnnouncementLoadDone = false
        lastKnownAnnouncementId = null

        premiumManager.loadForUser(uid) { expiredUid ->
            viewModelScope.launch {
                repo.expireElapsedPremium(expiredUid)
            }
        }

        viewModelScope.launch {
            repo.syncUserOnSignIn(user)
        }

        userDocJob = viewModelScope.launch {
            repo.observeUserAccount(uid)
                .catch { e -> if (e is CancellationException) throw e }
                .collect { account ->
                    if (account != null) {
                        _state.update { it.copy(userAccount = account) }
                        val serverMs = account.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
                        val justGranted = premiumManager.updateFromServer(account, serverMs)
                        if (justGranted) {
                            notifier.showPremiumGranted(account.premiumPlanLabel)
                            showToast("Tabriklaymiz! Premium (${account.premiumPlanLabel}) faollashtirildi!")
                        }
                    }
                }
        }

        announcementsJob = viewModelScope.launch {
            repo.observeAnnouncements()
                .catch { e -> if (e is CancellationException) throw e }
                .collect { list ->
                    val newest = list.firstOrNull()
                    if (!initialAnnouncementLoadDone) {
                        initialAnnouncementLoadDone = true
                        lastKnownAnnouncementId = newest?.id
                    } else if (newest != null && newest.id != lastKnownAnnouncementId) {
                        lastKnownAnnouncementId = newest.id
                        notifier.showAnnouncement(newest.id, newest.title, newest.body)
                        _state.update { it.copy(latestAnnouncementBanner = newest) }
                    }
                    _state.update { it.copy(announcements = list) }
                }
        }

        if (isAdmin) {
            adminUsersJob = viewModelScope.launch {
                repo.observeAllUsers()
                    .catch { e -> if (e is CancellationException) throw e }
                    .collect { users -> _state.update { it.copy(allUsers = users) } }
            }
            adminPackagesJob = viewModelScope.launch {
                repo.observeAllPublishedPackages()
                    .catch { e -> if (e is CancellationException) throw e }
                    .collect { pkgs -> _state.update { it.copy(allPackages = pkgs) } }
            }
        }
    }

    private fun cancelListeners() {
        userDocJob?.cancel()
        announcementsJob?.cancel()
        adminUsersJob?.cancel()
        adminPackagesJob?.cancel()
        userDocJob = null
        announcementsJob = null
        adminUsersJob = null
        adminPackagesJob = null
    }

    override fun onCleared() {
        Firebase.auth.removeAuthStateListener(authListener)
        otpCooldownJob?.cancel()
        cancelListeners()
        premiumManager.clearSession()
        super.onCleared()
    }
}
