package com.sonara.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Actions for calls and notifications. */
object Action {
    const val ALLOW = "ALLOW"     // Show with sound
    const val SILENCE = "SILENCE" // Show without sound
    const val BLOCK = "BLOCK"     // Dismiss
    const val ML = "ML"           // Use ML for app rules only
    const val DEFAULT = "DEFAULT" // No rule
}

/** An archived call or notification. */
@Entity(tableName = "notif", indices = [androidx.room.Index("postedAt")])
data class NotifRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pkg: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    val verdict: String,
    val verdictSource: String,
    val userLabel: String? = null,
    val isCall: Boolean = false,
    // Last row present at correction time. Imported predictions are not new decisions.
    val correctedAfter: Long? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val imported: Boolean = false,
    // An AlertOutcome code. Null for older rows and for notifications Sonara did not try to sound.
    val outcome: String? = null,
    // Android keeps it out of sight, see BackgroundNotice. False for rows saved before version 7.
    @androidx.room.ColumnInfo(defaultValue = "0") val background: Boolean = false,
)

/** A rule for an entire app. */
@Entity(tableName = "app_rule")
data class AppRule(
    @PrimaryKey val pkg: String,
    val appLabel: String,
    val action: String,
    val hits: Long = 0,
)

/** A substring match on the sender or message. */
@Entity(tableName = "sender_rule")
data class SenderRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pkg: String?,      // null matches all apps
    val pattern: String,   // Case-insensitive substring
    val inText: Boolean,   // Search the message as well as the title
    val action: String,
    val hits: Long = 0,
    val contentMode: String? = null,
    val titleFilter: String? = null,
)

/** A phone number rule. */
@Entity(tableName = "call_rule")
data class CallRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pattern: String,   // Digits with an optional wildcard, e.g. +7900*
    val action: String,    // ALLOW / BLOCK
    val hits: Long = 0,
)

/** Naive Bayes counts. The __doc__ token stores the class document count. */
@Entity(tableName = "bayes", primaryKeys = ["token", "label"])
data class BayesToken(
    val token: String,
    val label: String,
    val count: Int,
)
