package com.prompt3d

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.prompt3d.data.BridgeGenerator
import com.prompt3d.data.ChatMessage
import com.prompt3d.data.DemoGenerator
import com.prompt3d.data.GenerateRequest
import com.prompt3d.data.GenerateResult
import com.prompt3d.data.ModelGenerator
import com.prompt3d.data.Session
import com.prompt3d.data.SessionRepository
import com.prompt3d.data.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = SessionRepository(app)
    private val settings = SettingsStore(app)

    private val _session = MutableStateFlow(repo.load())
    val session: StateFlow<Session> = _session

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    init {
        if (_session.value.messages.isEmpty()) {
            val welcome = ChatMessage(
                id = 0,
                role = "assistant",
                text = "만들고 싶은 3D 모델을 말하거나 입력해 보세요.\n" +
                    "예: \"노란 오리 만들어줘\" → \"더 크게\" → \"납작하게\"\n\n" +
                    "브리지와 API 키를 설정하면 Claude + Blender MCP로 생성합니다."
            )
            val s = Session(messages = listOf(welcome))
            _session.value = s
            repo.save(s)
        }
    }

    fun send(prompt: String): Boolean {
        val text = prompt.trim()
        if (text.isEmpty() || _busy.value) return false

        val userMsg = ChatMessage(
            id = System.currentTimeMillis(),
            role = "user",
            text = text
        )
        var s = _session.value.copy(messages = _session.value.messages + userMsg)
        _session.value = s
        repo.save(s)
        _busy.value = true

        viewModelScope.launch {
            try {
                val cfg = settings.get()
                val generator: ModelGenerator = if (cfg.isConfigured) {
                    BridgeGenerator(getApplication(), cfg, s.bridgeSessionId)
                } else {
                    DemoGenerator(getApplication())
                }
                val history = s.messages.filter { it.role == "user" }.map { it.text }
                val result = generator.generate(
                    GenerateRequest(
                        prompt = text,
                        history = history,
                        previousModelPath = s.currentModelPath
                    )
                )

                s = when (result) {
                    is GenerateResult.Success -> {
                        if (result.file != null) {
                            val v = s.version + 1
                            val msg = ChatMessage(
                                id = System.currentTimeMillis(),
                                role = "assistant",
                                text = "v$v 모델을 만들었어요. 아래 버튼으로 확인하세요.\n" +
                                    result.note,
                                modelPath = result.file.absolutePath,
                                thumbnailPath = result.thumbnail?.absolutePath
                            )
                            s.copy(
                                messages = s.messages + msg,
                                currentModelPath = result.file.absolutePath,
                                version = v
                            )
                        } else {
                            val msg = ChatMessage(
                                id = System.currentTimeMillis(),
                                role = "assistant",
                                text = result.note
                            )
                            s.copy(messages = s.messages + msg)
                        }
                    }
                    is GenerateResult.Failure -> {
                        val msg = ChatMessage(
                            id = System.currentTimeMillis(),
                            role = "assistant",
                            text = "실패: ${result.message}"
                        )
                        s.copy(messages = s.messages + msg)
                    }
                }
                _session.value = s
                repo.save(s)
            } finally {
                _busy.value = false
            }
        }
        return true
    }

    fun resetSession() {
        val s = Session()
        _session.value = s
        repo.save(s)
    }
}