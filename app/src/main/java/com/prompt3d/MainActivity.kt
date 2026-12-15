package com.prompt3d

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.prompt3d.ui.ChatAdapter
import com.prompt3d.ui.color
import com.prompt3d.ui.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : AppCompatActivity() {

    private val vm: ChatViewModel by viewModels()
    private lateinit var adapter: ChatAdapter
    private lateinit var list: RecyclerView
    private lateinit var input: TextInputEditText
    private lateinit var progress: LinearProgressIndicator
    private lateinit var statusText: TextView

    private val micLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) input.setText(spoken)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.background))
        }

        val toolbar = MaterialToolbar(this).apply {
            title = "Prompt3D"
            subtitle = "v0.2.2 · 말로 만드는 3D 모델"
            setBackgroundColor(color(R.color.primary))
            setTitleTextColor(color(R.color.white))
            setSubtitleTextColor(0xCCFFFFFF.toInt())
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val resetBtn = toolbarButton("새 대화")
        val settingsBtn = toolbarButton("API 설정")
        actions.addView(resetBtn)
        actions.addView(settingsBtn)
        toolbar.addView(
            actions,
            Toolbar.LayoutParams(
                Toolbar.LayoutParams.WRAP_CONTENT,
                Toolbar.LayoutParams.WRAP_CONTENT,
                Gravity.END or Gravity.CENTER_VERTICAL
            )
        )
        root.addView(toolbar)

        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity).apply {
                stackFromEnd = true
            }
            setPadding(dp(4), dp(8), dp(4), dp(8))
            clipToPadding = false
        }
        adapter = ChatAdapter(
            { path -> openViewer(path) },
            { path -> openImage(path) }
        )
        list.adapter = adapter
        root.addView(
            list,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        progress = LinearProgressIndicator(this).apply {
            isIndeterminate = true
            visibility = View.GONE
            setIndicatorColor(color(R.color.primary))
        }
        root.addView(
            progress,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        statusText = TextView(this).apply {
            textSize = 13f
            setTextColor(color(R.color.text_secondary))
            setPadding(dp(14), 0, dp(14), dp(6))
            visibility = View.GONE
        }
        root.addView(
            statusText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val inputCard = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = dp(8).toFloat()
            setCardBackgroundColor(color(R.color.surface))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.setMargins(dp(10), dp(6), dp(10), dp(10))
            layoutParams = lp
        }
        val inputColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
        }
        val inputLayout = TextInputLayout(this).apply {
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            setBoxCornerRadii(
                dp(16).toFloat(), dp(16).toFloat(),
                dp(16).toFloat(), dp(16).toFloat()
            )
            hint = "예: 노란 오리 만들어줘 / 더 크게"
        }
        input = TextInputEditText(inputLayout.context).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            textSize = 16f
            setTextColor(color(R.color.text_primary))
            setOnEditorActionListener { _, actionId, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER
                if (actionId == EditorInfo.IME_ACTION_SEND ||
                    actionId == EditorInfo.IME_ACTION_DONE ||
                    (enter && event.action == KeyEvent.ACTION_DOWN)
                ) {
                    submitMessage()
                    true
                } else {
                    false
                }
            }
        }
        inputLayout.addView(input)
        inputColumn.addView(inputLayout)

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8), 0, 0)
        }
        val micBtn = MaterialButton(this).apply {
            text = "음성 입력"
            setTextColor(color(R.color.primary))
            backgroundTintList = ColorStateList.valueOf(color(R.color.surface))
            strokeColor = ColorStateList.valueOf(color(R.color.primary))
            strokeWidth = dp(1)
            cornerRadius = dp(14)
        }
        val sendBtn = MaterialButton(this).apply {
            text = "전송"
            setTextColor(color(R.color.white))
            backgroundTintList = ColorStateList.valueOf(color(R.color.primary))
            cornerRadius = dp(14)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginStart = dp(8)
            layoutParams = lp
        }
        buttonRow.addView(micBtn)
        buttonRow.addView(sendBtn)
        inputColumn.addView(buttonRow)
        inputCard.addView(inputColumn)
        root.addView(inputCard)
        setContentView(root)

        resetBtn.setOnClickListener { vm.resetSession() }
        settingsBtn.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        sendBtn.setOnClickListener { submitMessage() }
        micBtn.setOnClickListener { startVoiceInput() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.session.collect { s ->
                        adapter.submit(s.messages)
                        if (s.messages.isNotEmpty()) {
                            list.scrollToPosition(s.messages.size - 1)
                        }
                    }
                }
                launch {
                    vm.busy.collectLatest { b ->
                        progress.visibility = if (b) View.VISIBLE else View.GONE
                        statusText.visibility = if (b) View.VISIBLE else View.GONE
                        if (b) {
                            val started = System.currentTimeMillis()
                            while (true) {
                                val elapsed =
                                    ((System.currentTimeMillis() - started) / 1000).toInt()
                                statusText.text =
                                    "모델 생성 중... ${elapsed / 60}분 ${elapsed % 60}초"
                                delay(1000)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun submitMessage() {
        val text = input.text?.toString().orEmpty()
        when {
            text.isBlank() -> Toast.makeText(
                this, "메시지를 입력하세요", Toast.LENGTH_SHORT
            ).show()
            vm.busy.value -> Toast.makeText(
                this,
                "이전 요청을 처리 중입니다. 잠시만 기다려 주세요.",
                Toast.LENGTH_SHORT
            ).show()
            vm.send(text) -> {
                input.setText("")
                list.post {
                    val last = adapter.itemCount - 1
                    if (last >= 0) list.scrollToPosition(last)
                }
            }
        }
    }

    private fun toolbarButton(label: String): MaterialButton =
        MaterialButton(this).apply {
            text = label
            textSize = 13f
            setTextColor(color(R.color.white))
            backgroundTintList = ColorStateList.valueOf(0x00000000)
            strokeColor = ColorStateList.valueOf(0x66FFFFFF)
            strokeWidth = dp(1)
            cornerRadius = dp(12)
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(10), 0, dp(10), 0)
        }

    private fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "만들거나 수정할 내용을 말하세요")
        }
        try {
            micLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "음성 인식을 사용할 수 없습니다", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openViewer(path: String) {
        startActivity(
            Intent(this, ViewerActivity::class.java)
                .putExtra(ViewerActivity.EXTRA_PATH, path)
        )
    }

    private fun openImage(path: String) {
        try {
            val uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                File(path)
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "image/png")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "썸네일 보기"))
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "이미지를 열 수 없습니다: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}