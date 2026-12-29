package com.example.core

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

@Keep
@IgnoreExtraProperties
data class UserAccount(
    @DocumentId
    val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val photoUrl: String = "",
    val role: String = ROLE_USER,
    val premiumActive: Boolean = false,
    val premiumUnlimited: Boolean = false,
    val premiumExpiresAtMs: Long = 0L,
    val premiumPlanLabel: String = "Bepul",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
    val lastSeenAt: Timestamp? = null,
) {
    val effectiveUid: String
        get() = userId.ifBlank { id }

    companion object {
        const val ROLE_USER = "user"
        const val ROLE_ADMIN = "admin"
    }
}

@Keep
@IgnoreExtraProperties
data class Announcement(
    @DocumentId
    val id: String = "",
    val title: String = "",
    val body: String = "",
    val authorUid: String = "",
    val authorEmail: String = "",
    val createdAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class PublishedPackage(
    @DocumentId
    val id: String = "",
    val userId: String = "",
    val name: String = "",
    val version: String = "",
    val summary: String = "",
    val commands: List<String> = emptyList(),
    val fileCount: Int = 0,
    val createdAt: Timestamp? = null,
)

enum class OverlayScreen {
    NONE,
    LIBRARY_CREATOR,
    PREMIUM,
    ADMIN_PANEL,
}

data class ApkSigningInfo(
    val packageName: String,
    val sha1: String,
    val sha256: String,
)
