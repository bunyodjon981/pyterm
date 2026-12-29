package com.example.core

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest

object AuthHelper {
    const val ADMIN_EMAIL = "bunyodjonumaraliyev7@gmail.com"
    const val TELEGRAM_USERNAME = "bunyodjon09"
    private const val REGISTERED_SHA1_HEX = "f55fdd51fc2a9664db9ccf30a8bcc1f762d35c44"
    private const val TAG = "AuthHelper"

    fun isVerifiedAdmin(user: FirebaseUser?): Boolean {
        if (user == null) return false
        return user.isEmailVerified && user.email?.equals(ADMIN_EMAIL, ignoreCase = true) == true
    }

    fun isApkShaMismatch(context: Context): Boolean {
        val liveSha1 = getApkSigningFingerprints(context).sha1.replace(":", "").lowercase()
        if (liveSha1.isBlank() || liveSha1 == "topilmadi") return false
        return liveSha1 != REGISTERED_SHA1_HEX
    }

    tailrec fun Context?.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    suspend fun attemptAutoSignIn(context: Context): Result<FirebaseUser?> {
        val existing = Firebase.auth.currentUser
        if (existing != null) return Result.success(existing)

        val activity = context.findActivity() ?: return Result.success(null)
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        val serverClientId = if (resId != 0) runCatching { context.getString(resId) }.getOrDefault("") else ""
        if (serverClientId.isBlank()) return Result.success(null)

        val credentialManager = CredentialManager.create(activity)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setAutoSelectEnabled(true)
            .setServerClientId(serverClientId)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val result = credentialManager.getCredential(activity, request)
            val user = handleGoogleCredential(result.credential)
            Result.success(user)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: NoCredentialException) {
            Result.success(null)
        } catch (_: GetCredentialCancellationException) {
            Result.success(null)
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Auto sign-in skipped: ${e.message}")
            Result.success(null)
        } catch (e: Exception) {
            Log.w(TAG, "Auto sign-in failed: ${e.message}")
            Result.success(null)
        }
    }

    data class SignInFailure(
        val message: String,
        val isConfigError: Boolean = false,
    )

    class AuthConfigException(message: String, val isConfigError: Boolean = false) : Exception(message)

    suspend fun onGoogleSignInClicked(context: Context): Result<FirebaseUser> {
        val activity = context.findActivity()
            ?: return Result.failure(AuthConfigException("Ekran konteksti topilmadi", isConfigError = false))
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        val serverClientId = if (resId != 0) runCatching { context.getString(resId) }.getOrDefault("") else ""
        if (serverClientId.isBlank()) {
            return Result.failure(
                AuthConfigException(
                    "Google orqali kirish bu APK imzosi bilan sozlanmagan.",
                    isConfigError = true,
                ),
            )
        }

        val credentialManager = CredentialManager.create(activity)
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val result = credentialManager.getCredential(activity, request)
            val user = handleGoogleCredential(result.credential)
            Result.success(user)
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In cancelled/config mismatch: ${e.message}")
            val shaMismatch = isApkShaMismatch(context)
            val cancelledByConfig = e.message?.contains("cancel", ignoreCase = true) == false
            Result.failure(
                AuthConfigException(
                    when {
                        shaMismatch -> "Ushbu APK imzosi (SHA-1) o‘zgargan! Google orqali kirish uchun yangi kalitlarni Firebase sozlamalariga qo‘shing."
                        cancelledByConfig -> "Google orqali kirish ulanmadi. Ushbu APK imzosi mos emas bo‘lishi mumkin."
                        else -> "Kirish bekor qilindi"
                    },
                    isConfigError = shaMismatch || cancelledByConfig,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google credential: ${e.message}")
            val shaMismatch = isApkShaMismatch(context)
            Result.failure(
                AuthConfigException(
                    if (shaMismatch) {
                        "Ushbu APK imzosi (SHA-1) o‘zgargan! Google orqali kirish uchun yangi kalitlarni Firebase sozlamalariga qo‘shing."
                    } else {
                        "Qurilmada Google hisobi topilmadi. Sozlamalardan Google akkaunt qo‘shing."
                    },
                    isConfigError = shaMismatch,
                ),
            )
        } catch (e: GetCredentialException) {
            Log.e(TAG, "Google Sign-In failed", e)
            val shaMismatch = isApkShaMismatch(context)
            Result.failure(
                AuthConfigException(
                    if (shaMismatch) {
                        "Ushbu APK imzosi (SHA-1) o‘zgargan! Google orqali kirish uchun yangi kalitlarni Firebase sozlamalariga qo‘shing."
                    } else {
                        "Google orqali ulanib bo‘lmadi. APK SHA-1 / SHA-256 kalitlarini tekshiring."
                    },
                    isConfigError = true,
                ),
            )
        } catch (e: Exception) {
            Log.e(TAG, "Firebase auth failed", e)
            val msg = e.message.orEmpty()
            val shaMismatch = isApkShaMismatch(context)
            val looksLikeConfig = shaMismatch ||
                msg.contains("DEVELOPER_ERROR", ignoreCase = true) ||
                msg.contains("10:", ignoreCase = true) ||
                msg.contains("12500", ignoreCase = true)
            Result.failure(
                AuthConfigException(
                    if (shaMismatch) {
                        "Ushbu APK imzosi (SHA-1) o‘zgargan! Google orqali kirish uchun yangi kalitlarni Firebase sozlamalariga qo‘shing."
                    } else {
                        "Kirish xatosi: ${e.message ?: "ulanib bo‘lmadi"}"
                    },
                    isConfigError = looksLikeConfig,
                ),
            )
        }
    }

    private suspend fun handleGoogleCredential(credential: androidx.credentials.Credential): FirebaseUser {
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw IllegalStateException("Kutilmagan Google hisob javobi")
        }
        val googleIdTokenCredential = try {
            GoogleIdTokenCredential.createFrom(credential.data)
        } catch (e: GoogleIdTokenParsingException) {
            throw IllegalStateException("Google tokenni o‘qib bo‘lmadi", e)
        }
        val firebaseCredential = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
        val authResult = Firebase.auth.signInWithCredential(firebaseCredential).await()
        return authResult.user ?: throw IllegalStateException("Foydalanuvchi ma’lumoti topilmadi")
    }

    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            FirebaseAuth.getInstance().signOut()
            runCatching {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            }
        }
    }

    @Suppress("DEPRECATION")
    fun getApkSigningFingerprints(context: Context): ApkSigningInfo {
        val pm = context.packageManager
        val pkgName = context.packageName
        val certBytes: ByteArray? = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo
                val sigs = if (signingInfo?.hasMultipleSigners() == true) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo?.signingCertificateHistory
                }
                sigs?.firstOrNull()?.toByteArray()
            } else {
                val info = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNATURES)
                info.signatures?.firstOrNull()?.toByteArray()
            }
        }.getOrNull()

        if (certBytes == null) {
            return ApkSigningInfo(
                packageName = pkgName,
                sha1 = "Topilmadi",
                sha256 = "Topilmadi",
            )
        }

        return ApkSigningInfo(
            packageName = pkgName,
            sha1 = digestHex(certBytes, "SHA-1"),
            sha256 = digestHex(certBytes, "SHA-256"),
        )
    }

    private fun digestHex(bytes: ByteArray, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm).digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }
}
