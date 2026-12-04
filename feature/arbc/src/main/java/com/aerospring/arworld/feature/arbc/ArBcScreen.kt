package com.aerospring.arworld.feature.arbc

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import com.aerospring.arworld.core.data.repository.AdStatsReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.aerospring.arworld.core.ui.component.HelpItem
import com.aerospring.arworld.core.ui.component.SectionHelpDialog
import com.aerospring.arworld.core.ui.component.SectionHelpPrefs
import com.aerospring.arworld.feature.arbc.ar.ArBcSceneView
import com.aerospring.arworld.feature.arbc.data.ArBcAiAction
import com.aerospring.arworld.feature.arbc.data.ArBcAiChatResult
import com.aerospring.arworld.feature.arbc.data.ArBcAiChatTurn
import com.aerospring.arworld.feature.arbc.data.ArBcAiRepository
import com.aerospring.arworld.feature.arbc.data.ArBcRepository
import com.aerospring.arworld.feature.arbc.data.ArBcScene
import com.aerospring.arworld.feature.arbc.data.ArBcSceneFetchResult
import com.aerospring.arworld.feature.arbc.data.Interaction
import com.aerospring.arworld.feature.arbc.permissions.REQUIRED_ARBC_PERMISSIONS
import com.aerospring.arworld.feature.arbc.permissions.rememberArbcPermissionsGranted
import kotlinx.coroutines.launch
import java.util.Locale

/** Ключ для запоминания "справка по экрану визитки уже показана". */
private const val HELP_SECTION_KEY = "arbc_scene"

/** Краткая справка по экрану визитки — содержимое диалога по кнопке "i". */
private val arBcHelpItems = listOf(
    HelpItem(
        marker = "⏳",
        title = "Подожди загрузку",
        text = "Модели появятся перед тобой. Пока они загружаются, на их месте виден процент."
    ),
    HelpItem(
        marker = "👆",
        title = "Нажми на модель",
        text = "Модель можно нажать: она может открыть сайт компании или начать разговор " +
                "с ИИ-помощником. Самое интересное прячется за нажатием!"
    ),
    HelpItem(
        marker = "🤖",
        title = "ИИ-помощник",
        text = "Спроси голосом (значок микрофона) или напиши текстом. " +
                "Он может открыть сайт, набрать номер или написать письмо."
    ),
    HelpItem(
        marker = "📲",
        title = "Другая визитка",
        text = "Вернись назад и отсканируй другой QR-код — или выбери визитку на витрине."
    )
)

/**
 * Экран одной AR.Визитки. clientId приходит от ArBcQrScanScreen (см. ArBcEntryPoint) —
 * после того как пользователь отсканировал QR-код конкретной визитки внутри раздела.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArBcScreen(
    clientId: String,
    onBackClick: () -> Unit
) {
    var permissionsGranted by remember { mutableStateOf(false) }
    val initiallyGranted = rememberArbcPermissionsGranted()

    LaunchedEffect(initiallyGranted) {
        permissionsGranted = initiallyGranted
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        permissionsGranted = result.values.all { it }
    }

    var showHelp by remember { mutableStateOf(false) }

    // Автопоказ справки при ПЕРВОМ открытии визитки — когда разрешения уже выданы (иначе справка
    // наложилась бы на системный запрос камеры). Флаг ставим сразу в момент показа: справка не
    // повторяется, дальше — только по кнопке "i".
    val helpContext = LocalContext.current
    LaunchedEffect(permissionsGranted) {
        if (permissionsGranted && !SectionHelpPrefs.wasShown(helpContext, HELP_SECTION_KEY)) {
            showHelp = true
            SectionHelpPrefs.markShown(helpContext, HELP_SECTION_KEY)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AR.Визитка") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад"
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showHelp = true }) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "Справка"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (permissionsGranted) {
                var fetchResult by remember { mutableStateOf<ArBcSceneFetchResult?>(null) }
                LaunchedEffect(clientId) {
                    fetchResult = ArBcRepository.fetchScene(clientId)
                }

                when (val result = fetchResult) {
                    null -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))

                    is ArBcSceneFetchResult.Error -> Text(
                        text = "Не удалось загрузить AR.Визитку: ${result.message}",
                        modifier = Modifier.align(Alignment.Center).padding(16.dp)
                    )

                    is ArBcSceneFetchResult.Success -> {
                        val scene: ArBcScene = result.scene
                        val context = LocalContext.current
                        val coroutineScope = rememberCoroutineScope()

                        // Счётчик действий для отчётности о рекламе (только если визитка размечена).
                        val adStats = remember { AdStatsReporter.forSection(ARBC_AD_SECTION) }
                        DisposableEffect(Unit) {
                            onDispose { CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { adStats.flush() } }
                        }

                        // Вся переписка с ИИ-помощником за время нахождения на этом экране.
                        // Живёт до выхода со сцены — специально НЕ сбрасывается между
                        // повторными тапами по модели, чтобы разговор оставался цельным.
                        var chatHistory by remember { mutableStateOf<List<ArBcAiChatTurn>>(emptyList()) }
                        var chatDialogOpen by remember { mutableStateOf(false) }
                        var isSending by remember { mutableStateOf(false) }
                        var isListening by remember { mutableStateOf(false) }

                        // SpeechRecognizer и TextToSpeech — тяжёлые системные объекты со своим
                        // жизненным циклом, создаём один раз на экран и обязательно освобождаем
                        // через DisposableEffect (иначе утечка ресурсов распознавания/движка речи
                        // при уходе с экрана).
                        val speechRecognizer = remember {
                            if (SpeechRecognizer.isRecognitionAvailable(context)) {
                                SpeechRecognizer.createSpeechRecognizer(context)
                            } else {
                                null
                            }
                        }
                        DisposableEffect(Unit) {
                            onDispose { speechRecognizer?.destroy() }
                        }

                        var textToSpeech by remember { mutableStateOf<TextToSpeech?>(null) }
                        DisposableEffect(Unit) {
                            val instance = TextToSpeech(context) { status ->
                                if (status == TextToSpeech.SUCCESS) {
                                    textToSpeech?.language = Locale.forLanguageTag("ru-RU")
                                }
                            }
                            textToSpeech = instance
                            onDispose { instance.shutdown() }
                        }

                        // viaVoice передаётся параметром вызова, а не общим mutable-флагом —
                        // чтобы озвучка ответа безошибочно относилась именно к тому вопросу,
                        // который её вызвал, даже если печатный и голосовой запрос пересекутся.
                        fun sendMessage(text: String, viaVoice: Boolean) {
                            val historyBeforeThisMessage = chatHistory
                            chatHistory = chatHistory + ArBcAiChatTurn(role = "user", content = text)
                            isSending = true
                            coroutineScope.launch {
                                when (
                                    val chatResult = ArBcAiRepository.chat(
                                        context = context,
                                        clientId = clientId,
                                        message = text,
                                        history = historyBeforeThisMessage
                                    )
                                ) {
                                    is ArBcAiChatResult.Success -> {
                                        chatHistory = chatHistory + ArBcAiChatTurn(
                                            role = "assistant",
                                            content = chatResult.reply
                                        )
                                        chatResult.action?.let { executeAiAction(it, context) }
                                        if (viaVoice) {
                                            textToSpeech?.speak(
                                                stripMarkdownForSpeech(chatResult.reply),
                                                TextToSpeech.QUEUE_FLUSH,
                                                null,
                                                "arbc-ai-reply"
                                            )
                                        }
                                    }
                                    is ArBcAiChatResult.Error -> {
                                        chatHistory = chatHistory + ArBcAiChatTurn(
                                            role = "assistant",
                                            content = "Ошибка: ${chatResult.message}"
                                        )
                                    }
                                }
                                isSending = false
                            }
                        }

                        // Hands-free по решению Aero: распознанный текст уходит сразу в
                        // sendMessage, без промежуточного показа в поле ввода на подтверждение.
                        fun startVoiceInput() {
                            if (speechRecognizer == null) {
                                Toast.makeText(
                                    context,
                                    "Голосовой ввод недоступен на этом устройстве",
                                    Toast.LENGTH_SHORT
                                ).show()
                                return
                            }
                            if (isListening || isSending) return

                            val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(
                                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                )
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                            }

                            speechRecognizer.setRecognitionListener(object : RecognitionListener {
                                override fun onReadyForSpeech(params: Bundle?) {}
                                override fun onBeginningOfSpeech() {}
                                override fun onRmsChanged(rmsdB: Float) {}
                                override fun onBufferReceived(buffer: ByteArray?) {}
                                override fun onEndOfSpeech() {}
                                override fun onPartialResults(partialResults: Bundle?) {}
                                override fun onEvent(eventType: Int, params: Bundle?) {}

                                override fun onError(error: Int) {
                                    isListening = false
                                    Toast.makeText(
                                        context,
                                        "Не удалось распознать речь, попробуйте ещё раз",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }

                                override fun onResults(results: Bundle?) {
                                    isListening = false
                                    val recognized = results
                                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                        ?.firstOrNull()
                                    if (!recognized.isNullOrBlank()) {
                                        sendMessage(recognized, viaVoice = true)
                                    }
                                }
                            })

                            isListening = true
                            speechRecognizer.startListening(recognizerIntent)
                        }

                        val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.RequestPermission()
                        ) { granted ->
                            if (granted) {
                                startVoiceInput()
                            } else {
                                Toast.makeText(
                                    context,
                                    "Без доступа к микрофону голосовой ввод недоступен",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }

                        ArBcSceneView(
                            scene = scene,
                            onInteraction = { interaction ->
                                if (scene.ad != null && interaction != Interaction.Unknown) {
                                    adStats.action(clientId, scene.ad.erid)
                                }
                                when (interaction) {
                                    is Interaction.OpenUrl -> {
                                        try {
                                            val uri = Uri.parse(interaction.url)
                                            if (uri.scheme == "https" && uri.host == "services.ar-to-business.ru" &&
                                                uri.pathSegments == listOf("ai", clientId, "assistant")) {
                                                chatDialogOpen = true
                                            } else {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                            }
                                        } catch (e: Exception) {
                                            Toast.makeText(
                                                context,
                                                "Не удалось открыть ссылку",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                    is Interaction.ActivateAI -> {
                                        // Локальное приветствие первым тапом — не уходит на
                                        // сервер отдельным запросом, просто задаёт тон диалога
                                        // (не тратим LLM-вызов на пустое приветствие).
                                        if (chatHistory.isEmpty()) {
                                            chatHistory = listOf(
                                                ArBcAiChatTurn(
                                                    role = "assistant",
                                                    content = "Здравствуйте! Чем могу помочь?"
                                                )
                                            )
                                        }
                                        chatDialogOpen = true
                                    }
                                    Interaction.Unknown -> {
                                        // Неизвестный тип интеракции (например, появившийся
                                        // сначала в веб-версии) — молча игнорируем, не падаем.
                                        android.util.Log.d("ArBcScreen", "unknown interaction")
                                    }
                                }
                            },
                            onBackgroundClick = { },
                            onSessionCreated = { },
                            modifier = Modifier.fillMaxSize()
                        )

                        // Маркировка рекламы: пока визитка в Витрине AR.Мир, строка видна поверх сцены
                        // (в том числе при входе по QR). Текст можно выделить и скопировать.
                        scene.ad?.line?.let { adLine ->
                            SelectionContainer(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                            ) {
                                Text(
                                    text = adLine,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier
                                        .background(Color(0x99000000), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        scene.ad?.testBanner?.let { banner ->
                            AdTestBanner(
                                text = banner,
                                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                            )
                        }

                        if (chatDialogOpen) {
                            ArBcAiChatDialog(
                                messages = chatHistory,
                                isSending = isSending,
                                isListening = isListening,
                                onSendMessage = { text -> sendMessage(text, viaVoice = false) },
                                onMicClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        startVoiceInput()
                                    } else {
                                        recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                onDismiss = { chatDialogOpen = false }
                            )
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.align(Alignment.Center)) {
                    Text("Для работы AR.Визитки нужен доступ к камере.")
                    Button(onClick = { permissionLauncher.launch(REQUIRED_ARBC_PERMISSIONS) }) {
                        Text("Предоставить доступ")
                    }
                }
            }
        }
    }

    if (showHelp) {
        SectionHelpDialog(
            title = "Как пользоваться",
            items = arBcHelpItems,
            onDismiss = { showHelp = false }
        )
    }
}

/** Выполняет действие, которое попросил сделать ИИ-помощник (перейти на сайт,
 *  позвонить, открыть письмо) — url/phone/email уже провалидированы на сервере
 *  (см. _extract_action в arbc.py), здесь только маппинг в системный Intent. */
private fun executeAiAction(action: ArBcAiAction, context: android.content.Context) {
    val intent = when (action.type) {
        "open_url" -> action.url?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)) }
        "call_phone" -> action.phone?.let { Intent(Intent.ACTION_DIAL, Uri.parse("tel:$it")) }
        "compose_email" -> action.email?.let { email ->
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
                action.subject?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
            }
        }
        else -> null
    }
    try {
        intent?.let { context.startActivity(it) }
    } catch (e: Exception) {
        Toast.makeText(context, "Не удалось выполнить действие", Toast.LENGTH_SHORT).show()
    }
}

/** Убирает markdown-разметку перед озвучкой — иначе TextToSpeech читает "**"/"#"
 *  и другие служебные символы буквально. Визуальный текст в чате не трогаем. */
private fun stripMarkdownForSpeech(text: String): String {
    return text
        .replace(Regex("\\*\\*(.*?)\\*\\*"), "$1")
        .replace(Regex("__(.*?)__"), "$1")
        .replace(Regex("`(.*?)`"), "$1")
        .replace(Regex("(?m)^#{1,6}\\s*"), "")
        .replace(Regex("(?m)^[-*•]\\s*"), "")
}