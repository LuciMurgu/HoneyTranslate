package com.honeytranslate.fakechat

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Person
import android.os.Bundle

/** Posts one chat notification the way WhatsApp does (MessagingStyle), then closes. */
class PostActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val who = intent.getStringExtra("who") ?: "Alex"
        val texts = (intent.getStringExtra("texts") ?: "Hello").split('|').filter { it.isNotBlank() }
        val group = intent.getBooleanExtra("group", false)
        val tag = intent.getStringExtra("tag") ?: who

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("chats", "Chats", NotificationManager.IMPORTANCE_HIGH))
        val me = Person.Builder().setName("You").build()
        val them = Person.Builder().setName(who).setKey(who).build()
        val style = Notification.MessagingStyle(me)
            .setConversationTitle(if (group) "Family group" else who)
            .setGroupConversation(group)
        val start = System.currentTimeMillis() - texts.size * 1000L
        // "me:" marks a message the phone's owner wrote (no person, as WhatsApp does).
        texts.forEachIndexed { i, t ->
            if (t.startsWith("me:")) style.addMessage(t.removePrefix("me:"), start + i * 1000L, null as Person?)
            else style.addMessage(t, start + i * 1000L, them)
        }
        val n = Notification.Builder(this, "chats")
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(who)
            .setContentText(texts.last())
            .setStyle(style)
            .setShortcutId("chat-$tag")
            .build()
        nm.notify(tag.hashCode(), n)
        finish()
    }
}
