package com.aerospring.arworld.core.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.aerospring.arworld.core.data.network.AssistantConsent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun AssistantConsentGate(onClose: () -> Unit, chat: @Composable (onRevoke: () -> Unit) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var active by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var revoke by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun perform(action: suspend () -> Unit) {
        busy = true
        error = null
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Нет связи с сервером"
        } finally {
            busy = false
        }
    }

    LaunchedEffect(checking) {
        if (checking) perform {
            active = AssistantConsent.active(context)
            checking = false
        }
    }
    if (active && !revoke) {
        chat { revoke = true }
        return
    }

    val dismiss = {
        if (!busy || checking) {
            if (revoke) { revoke = false; error = null } else onClose()
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (revoke) "Отозвать согласие?" else "ИИ-помощник") },
        text = {
            Text(error ?: when {
                checking -> "Проверяем согласие…"
                revoke -> "После отзыва для нового обращения потребуется согласие."
                else -> "Я разрешаю ИП Кузьменко Александру Владимировичу передавать текст моих вопросов и историю текущего диалога сервису DeepSeek в Китай для ответа ИИ-помощника. При диктовке передаётся распознанный текст. Согласие можно отозвать в помощнике."
            })
        },
        confirmButton = {
            if (!checking || error != null) TextButton(enabled = !busy, onClick = {
                scope.launch {
                    perform {
                        when {
                            checking -> { active = AssistantConsent.active(context); checking = false }
                            revoke -> { AssistantConsent.revoke(context); onClose() }
                            else -> { AssistantConsent.accept(context); active = true }
                        }
                    }
                }
            }) { Text(if (checking) "Повторить" else if (revoke) "Отозвать" else "Согласен") }
        },
        dismissButton = {
            TextButton(onClick = dismiss, enabled = !busy || checking) {
                Text(if (revoke || checking) "Назад" else "Отказаться")
            }
        }
    )
}
