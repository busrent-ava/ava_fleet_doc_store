package com.example.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.data.model.FleetRecord
import com.example.data.model.RecordTab
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@Keep
@IgnoreExtraProperties
data class FirestoreFleetRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val tab: String = "drivers",
    val type: String = "",
    val name: String = "",
    val docNumber: String = "",
    val phone: String = "",
    val whatsapp: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val trn: String = "",
    val accountDetails: String = "",
    val location: String = "",
    val issueDate: String = "",
    val expiryDate: String = "",
    val vatExpiryDate: String = "",
    val dutyStart: String = "",
    val dutyStop: String = "",
    val driveUrl: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toDomain(): FleetRecord {
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return FleetRecord(
            id = id,
            tab = RecordTab.fromKey(tab),
            type = type,
            name = name,
            docNumber = docNumber,
            phone = phone,
            whatsapp = whatsapp,
            ownerId = ownerId,
            ownerName = ownerName,
            trn = trn,
            accountDetails = accountDetails,
            location = location,
            issueDate = issueDate,
            expiryDate = expiryDate,
            vatExpiryDate = vatExpiryDate,
            dutyStart = dutyStart,
            dutyStop = dutyStop,
            driveUrl = driveUrl,
            updatedAt = updatedAt?.toDate()?.let { isoFormat.format(it) }.orEmpty(),
            synced = true
        )
    }
}

class FirestoreFleetRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun userRecordsCollection(uid: String) =
        db.collection("users").document(uid).collection("fleet_records")

    fun observeFleetRecords(uid: String): Flow<List<FleetRecord>> = flow {
        require(uid.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$uid/fleet_records"
        emitAll(
            userRecordsCollection(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FirestoreFleetRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).map { it.toDomain() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertRecord(record: FleetRecord, isNew: Boolean): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/fleet_records/${record.id}"
        return try {
            val uid = requireUserId()
            require(record.id.isNotBlank() && record.id.length <= 128) { "Invalid record ID" }
            require(record.name.isNotBlank() && record.name.length <= 160) { "Name must be 1..160 characters" }
            require(record.expiryDate.isNotBlank() && record.expiryDate.length <= 32) { "Expiry date is required" }

            val docRef = userRecordsCollection(uid).document(record.id)
            docPath = docRef.path

            val safeTab = record.tab.key
            val exists = if (isNew) false else docRef.get().await().exists()

            if (!exists) {
                // Full create payload aligned 1:1 with firestore.rules (no "id" key)
                val createPayload = mapOf(
                    "userId" to uid,
                    "tab" to safeTab,
                    "type" to record.type.take(40),
                    "name" to record.name.take(160),
                    "docNumber" to record.docNumber.take(120),
                    "phone" to record.phone.take(60),
                    "whatsapp" to record.whatsapp.take(60),
                    "ownerId" to record.ownerId.take(128),
                    "ownerName" to record.ownerName.take(160),
                    "trn" to record.trn.take(40),
                    "accountDetails" to record.accountDetails.take(200),
                    "location" to record.location.take(160),
                    "issueDate" to record.issueDate.take(32),
                    "expiryDate" to record.expiryDate.take(32),
                    "vatExpiryDate" to record.vatExpiryDate.take(32),
                    "dutyStart" to record.dutyStart.take(40),
                    "dutyStop" to record.dutyStop.take(40),
                    "driveUrl" to record.driveUrl.take(500),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createPayload).await()
            } else {
                // Partial update preserving immutable userId, tab, and createdAt
                val updatePayload = mapOf(
                    "type" to record.type.take(40),
                    "name" to record.name.take(160),
                    "docNumber" to record.docNumber.take(120),
                    "phone" to record.phone.take(60),
                    "whatsapp" to record.whatsapp.take(60),
                    "ownerId" to record.ownerId.take(128),
                    "ownerName" to record.ownerName.take(160),
                    "trn" to record.trn.take(40),
                    "accountDetails" to record.accountDetails.take(200),
                    "location" to record.location.take(160),
                    "issueDate" to record.issueDate.take(32),
                    "expiryDate" to record.expiryDate.take(32),
                    "vatExpiryDate" to record.vatExpiryDate.take(32),
                    "dutyStart" to record.dutyStart.take(40),
                    "dutyStop" to record.dutyStop.take(40),
                    "driveUrl" to record.driveUrl.take(500),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (isNew) OperationType.CREATE else OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateDuty(recordId: String, dutyStart: String, dutyStop: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/fleet_records/$recordId"
        return try {
            val uid = requireUserId()
            require(recordId.isNotBlank()) { "Record ID must not be blank" }
            val docRef = userRecordsCollection(uid).document(recordId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "dutyStart" to dutyStart.take(40),
                    "dutyStop" to dutyStop.take(40),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteRecord(recordId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/fleet_records/$recordId"
        return try {
            val uid = requireUserId()
            require(recordId.isNotBlank()) { "Record ID must not be blank" }
            val docRef = userRecordsCollection(uid).document(recordId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
