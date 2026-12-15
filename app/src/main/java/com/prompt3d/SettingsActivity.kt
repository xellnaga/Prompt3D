package com.prompt3d

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.prompt3d.data.ApiSettings
import com.prompt3d.data.SettingsStore
import com.prompt3d.ui.color
import com.prompt3d.ui.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

class SettingsActivity : AppCompatActivity() {

    private val store by lazy { SettingsStore(this) }
    private lateinit var bridgeUrl: TextInputEditText
    private lateinit var apiKey: TextInputEditText
    private lateinit var model: TextInputEditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(color(R.color.background))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        val title = TextView(this).apply {
            text = "API 설정"
            textSize = 24f
            setTextColor(color(R.color.primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val subtitle = TextView(this).apply {
            text = "브리지와 CoralBricks 계정을 연결합니다"
            textSize = 14f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(4), 0, dp(12))
        }
        root.addView(title)
        root.addView(subtitle)

        val (bridgeLayout, bridgeEdit) = inputBlock(
            "브리지 URL",
            "http://127.0.0.1:8787"
        )
        val (keyLayout, keyEdit) = inputBlock(
            "CoralBricks API Key",
            "cb_... (본인 키)",
            password = true
        )
        val (modelLayout, modelEdit) = inputBlock(
            "모델 ID",
            "amazon-ergo-1.0-value"
        )
        bridgeUrl = bridgeEdit
        apiKey = keyEdit
        model = modelEdit
        root.addView(bridgeLayout)
        root.addView(keyLayout)
        root.addView(modelLayout)

        val infoCard = MaterialCardView(this).apply {
            radius = dp(16).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(color(R.color.info_bg))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(18)
            layoutParams = lp
        }
        val infoText = TextView(this).apply {
            text = "앱은 로컬 브리지(Claude Code + Blender MCP)로 모델을 만듭니다.\n" +
                "브리지는 입력한 CoralBricks 키로 LLM을 호출합니다.\n" +
                "키는 폰에만 저장되며 브리지로만 전송됩니다.\n" +
                "비워두면 데모 모드로 동작합니다."
            textSize = 14f
            setTextColor(color(R.color.info_text))
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        infoCard.addView(infoText)
        root.addView(infoCard)

        val testButton = MaterialButton(this).apply {
            text = "브리지 연결 테스트"
            setTextColor(color(R.color.primary))
            backgroundTintList = ColorStateList.valueOf(color(R.color.surface))
            strokeColor = ColorStateList.valueOf(color(R.color.primary))
            strokeWidth = dp(1)
            cornerRadius = dp(14)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(18)
            layoutParams = lp
        }
        val save = MaterialButton(this).apply {
            text = "저장"
            setTextColor(color(R.color.white))
            backgroundTintList = ColorStateList.valueOf(color(R.color.primary))
            cornerRadius = dp(14)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(10)
            layoutParams = lp
        }
        root.addView(testButton)
        root.addView(save)
        scroll.addView(root)
        setContentView(scroll)

        lifecycleScope.launch {
            val s = store.get()
            bridgeUrl.setText(s.bridgeUrl)
            apiKey.setText(s.apiKey)
            model.setText(s.model)
        }

        testButton.setOnClickListener {
            val url = bridgeUrl.text.toString().trim().trimEnd('/') + "/health"
            lifecycleScope.launch {
                val message = try {
                    withContext(Dispatchers.IO) {
                        URL(url).readText()
                    }
                    "브리지 연결 성공"
                } catch (e: Exception) {
                    "연결 실패: ${e.message}"
                }
                Toast.makeText(this@SettingsActivity, message, Toast.LENGTH_LONG).show()
            }
        }

        save.setOnClickListener {
            lifecycleScope.launch {
                store.save(
                    ApiSettings(
                        bridgeUrl = bridgeUrl.text.toString(),
                        apiKey = apiKey.text.toString(),
                        model = model.text.toString()
                    )
                )
                Toast.makeText(this@SettingsActivity, "저장했습니다", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun inputBlock(
        labelText: String,
        hintText: String,
        password: Boolean = false
    ): Pair<TextInputLayout, TextInputEditText> {
        val layout = TextInputLayout(this).apply {
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            setBoxCornerRadii(
                dp(14).toFloat(), dp(14).toFloat(),
                dp(14).toFloat(), dp(14).toFloat()
            )
            hint = labelText
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(12)
            layoutParams = lp
        }
        val edit = TextInputEditText(layout.context).apply {
            hint = hintText
            textSize = 15f
            setTextColor(color(R.color.text_primary))
            setHintTextColor(color(R.color.text_secondary))
            if (password) {
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }
        layout.addView(edit)
        return layout to edit
    }
}