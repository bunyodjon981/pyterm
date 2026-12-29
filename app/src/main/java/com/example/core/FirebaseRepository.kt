package com.example.core

import android.content.Context
import com.example.R
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

class FirebaseRepository(context: Context) {

    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(
        context.getString(R.string.firestore_database_id),
    )

    private val usersCol = db.collection("users")
    private val announcementsCol = db.collection("announcements")
    private val packagesCol = db.collection("publishedPackages")

    suspend fun syncUserOnSignIn(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        if (uid.isBlank()) return Result.failure(IllegalArgumentException("UID bo‘sh"))
        val email = user.email?.trim().orEmpty()
        if (email.length < 3) return Result.failure(IllegalArgumentException("Email topilmadi"))
        val displayName = user.displayName?.trim()?.take(100)?.takeIf { it.isNotEmpty() }
            ?: email.substringBefore('@').take(100)
        val photoUrl = user.photoUrl?.toString()?.take(500).orEmpty()
        val isVerifiedAdmin = AuthHelper.isVerifiedAdmin(user)

        return try {
            val docRef = usersCol.document(uid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                val data = hashMapOf<String, Any?>(
                    "userId" to uid,
                    "email" to email,
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "role" to if (isVerifiedAdmin) UserAccount.ROLE_ADMIN else UserAccount.ROLE_USER,
                    "premiumActive" to false,
                    "premiumUnlimited" to false,
                    "premiumExpiresAtMs" to 0L,
                    "premiumPlanLabel" to "Bepul",
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(data).await()
            } else {
                val updates = hashMapOf<String, Any?>(
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                if (isVerifiedAdmin && snap.getString("role") != UserAccount.ROLE_ADMIN) {
                    updates["role"] = UserAccount.ROLE_ADMIN
                }
                docRef.update(updates).await()
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/$uid")
            Result.failure(e)
        }
    }

    fun observeUserAccount(uid: String): Flow<UserAccount?> = callbackFlow {
        if (uid.isBlank()) {
            trySend(null)
            close()
            return@callbackFlow
        }
        val reg = usersCol.document(uid).addSnapshotListener { snap, error ->
            if (error != null) {
                handleFirestoreError(error, OperationType.GET, "users/$uid")
                return@addSnapshotListener
            }
            val account = snap?.takeIf { it.exists() }?.let { parseUser(it) }
            trySend(account)
        }
        awaitClose { reg.remove() }
    }

    fun observeAllUsers(): Flow<List<UserAccount>> = callbackFlow {
        val reg = usersCol
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "users")
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { parseUser(it) }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    suspend fun grantOrRevokePremium(
        targetUid: String,
        active: Boolean,
        unlimited: Boolean,
        expiresAtMs: Long,
        planLabel: String,
    ): Result<Unit> {
        val safeLabel = planLabel.trim().take(60).ifEmpty { if (active) "Premium" else "Bepul" }
        val safeExpires = when {
            !active -> 0L
            unlimited -> 0L
            else -> expiresAtMs.coerceIn(0L, MAX_EXPIRES_MS)
        }
        return try {
            usersCol.document(targetUid).update(
                mapOf(
                    "premiumActive" to active,
                    "premiumUnlimited" to (active && unlimited),
                    "premiumExpiresAtMs" to safeExpires,
                    "premiumPlanLabel" to safeLabel,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$targetUid")
            Result.failure(e)
        }
    }

    suspend fun expireElapsedPremium(uid: String): Result<Unit> {
        return try {
            usersCol.document(uid).update(
                mapOf(
                    "premiumActive" to false,
                    "premiumUnlimited" to false,
                    "premiumExpiresAtMs" to 0L,
                    "premiumPlanLabel" to "Bepul",
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid")
            Result.failure(e)
        }
    }

    fun observeAnnouncements(): Flow<List<Announcement>> = callbackFlow {
        val reg = announcementsCol
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(20)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "announcements")
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { parseAnnouncement(it) }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    suspend fun publishAnnouncement(
        author: FirebaseUser,
        title: String,
        body: String,
    ): Result<Unit> {
        val cleanTitle = title.trim().take(100)
        val cleanBody = body.trim().take(1000)
        val authorEmail = author.email?.trim().orEmpty()
        if (cleanTitle.isEmpty() || cleanBody.isEmpty()) {
            return Result.failure(IllegalArgumentException("Sarlavha va matn bo‘sh bo‘lmasligi kerak"))
        }
        return try {
            val data = hashMapOf<String, Any>(
                "title" to cleanTitle,
                "body" to cleanBody,
                "authorUid" to author.uid,
                "authorEmail" to authorEmail,
                "createdAt" to FieldValue.serverTimestamp(),
            )
            announcementsCol.add(data).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "announcements")
            Result.failure(e)
        }
    }

    suspend fun recordPublishedPackage(
        ownerUid: String,
        result: PublishResult,
        summary: String,
    ): Result<Unit> {
        return try {
            val data = hashMapOf<String, Any>(
                "userId" to ownerUid,
                "name" to result.normalizedName.take(80),
                "version" to result.version.take(40),
                "summary" to summary.trim().take(300),
                "commands" to result.entryPoints.take(30),
                "fileCount" to result.fileCount.coerceIn(0, 500),
                "createdAt" to FieldValue.serverTimestamp(),
            )
            packagesCol.add(data).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "publishedPackages")
            Result.failure(e)
        }
    }

    fun observeAllPublishedPackages(): Flow<List<PublishedPackage>> = callbackFlow {
        val reg = packagesCol
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(100)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "publishedPackages")
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { parsePackage(it) }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    fun observeMyPublishedPackages(uid: String): Flow<List<PublishedPackage>> = callbackFlow {
        if (uid.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val reg = packagesCol
            .whereEqualTo("userId", uid)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, "publishedPackages")
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { parsePackage(it) }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    private fun parseUser(doc: DocumentSnapshot): UserAccount? {
        val data = doc.data ?: return null
        return UserAccount(
            id = doc.id,
            userId = (data["userId"] as? String).orEmpty().ifBlank { doc.id },
            email = (data["email"] as? String).orEmpty(),
            displayName = (data["displayName"] as? String).orEmpty(),
            photoUrl = (data["photoUrl"] as? String).orEmpty(),
            role = (data["role"] as? String) ?: UserAccount.ROLE_USER,
            premiumActive = data["premiumActive"] as? Boolean ?: false,
            premiumUnlimited = data["premiumUnlimited"] as? Boolean ?: false,
            premiumExpiresAtMs = (data["premiumExpiresAtMs"] as? Number)?.toLong() ?: 0L,
            premiumPlanLabel = (data["premiumPlanLabel"] as? String).orEmpty().ifBlank { "Bepul" },
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            lastSeenAt = doc.getTimestamp("lastSeenAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
        )
    }

    private fun parseAnnouncement(doc: DocumentSnapshot): Announcement? {
        val data = doc.data ?: return null
        return Announcement(
            id = doc.id,
            title = (data["title"] as? String).orEmpty(),
            body = (data["body"] as? String).orEmpty(),
            authorUid = (data["authorUid"] as? String).orEmpty(),
            authorEmail = (data["authorEmail"] as? String).orEmpty(),
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
        )
    }

    private fun parsePackage(doc: DocumentSnapshot): PublishedPackage? {
        val data = doc.data ?: return null
        val cmds = (data["commands"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        return PublishedPackage(
            id = doc.id,
            userId = (data["userId"] as? String).orEmpty(),
            name = (data["name"] as? String).orEmpty(),
            version = (data["version"] as? String).orEmpty(),
            summary = (data["summary"] as? String).orEmpty(),
            commands = cmds,
            fileCount = (data["fileCount"] as? Number)?.toInt() ?: 0,
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
        )
    }

    companion object {
        private const val MAX_EXPIRES_MS = 4_102_444_800_000L
    }
}
