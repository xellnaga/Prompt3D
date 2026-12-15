package com.prompt3d

import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.prompt3d.data.Stl
import com.prompt3d.ui.ModelRenderer
import com.prompt3d.ui.color
import com.prompt3d.ui.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ViewerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATH = "path"
    }

    private lateinit var glView: GLSurfaceView
    private val renderer = ModelRenderer()
    private var lastX = 0f
    private var lastY = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val path = intent.getStringExtra(EXTRA_PATH)
        if (path == null) {
            finish()
            return
        }
        val file = File(path)

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }

        val root = FrameLayout(this)
        root.addView(
            glView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val topCard = MaterialCardView(this).apply {
            radius = dp(16).toFloat()
            cardElevation = dp(4).toFloat()
            setCardBackgroundColor(color(R.color.surface))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val closeBtn = barButton("닫기", primaryText = true)
        val title = TextView(this).apply {
            text = "3D 미리보기"
            textSize = 17f
            setTextColor(color(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val shareBtn = barButton("공유", primaryText = false)
        bar.addView(closeBtn)
        bar.addView(title)
        bar.addView(shareBtn)
        topCard.addView(bar)
        val topLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        )
        topLp.setMargins(dp(12), dp(12), dp(12), dp(12))
        root.addView(topCard, topLp)

        val hintCard = MaterialCardView(this).apply {
            radius = dp(12).toFloat()
            cardElevation = dp(2).toFloat()
            setCardBackgroundColor(color(R.color.surface))
        }
        val hint = TextView(this).apply {
            text = "드래그: 회전 · 핀치: 확대/축소"
            textSize = 13f
            setTextColor(color(R.color.text_secondary))
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        hintCard.addView(hint)
        val hintLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        )
        hintLp.setMargins(dp(12), dp(12), dp(12), dp(20))
        root.addView(hintCard, hintLp)

        setContentView(root)

        val scaleDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    renderer.distance =
                        (renderer.distance / detector.scaleFactor).coerceIn(0.6f, 20f)
                    return true
                }
            }
        )

        glView.setOnTouchListener { _, e ->
            scaleDetector.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = e.x
                    lastY = e.y
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!scaleDetector.isInProgress) {
                        renderer.angleY += (e.x - lastX) * 0.4f
                        renderer.angleX += (e.y - lastY) * 0.4f
                    }
                    lastX = e.x
                    lastY = e.y
                }
            }
            true
        }

        closeBtn.setOnClickListener { finish() }
        shareBtn.setOnClickListener { shareFile(file) }

        lifecycleScope.launch {
            if (file.extension.lowercase() == "stl") {
                try {
                    val tris = withContext(Dispatchers.IO) { Stl.read(file) }
                    glView.queueEvent { renderer.setTriangles(tris) }
                } catch (e: Exception) {
                    Toast.makeText(
                        this@ViewerActivity,
                        "STL을 읽지 못했습니다: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                Toast.makeText(
                    this@ViewerActivity,
                    "미리보기는 STL만 지원합니다. 공유 버튼으로 다른 앱에서 여세요.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun barButton(label: String, primaryText: Boolean): MaterialButton =
        MaterialButton(this).apply {
            text = label
            textSize = 13f
            cornerRadius = dp(12)
            if (primaryText) {
                setTextColor(color(R.color.primary))
                backgroundTintList = ColorStateList.valueOf(0x00000000)
            } else {
                setTextColor(color(R.color.white))
                backgroundTintList = ColorStateList.valueOf(color(R.color.primary))
            }
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12), 0, dp(12), 0)
        }

    override fun onResume() {
        super.onResume()
        if (::glView.isInitialized) glView.onResume()
    }

    override fun onPause() {
        if (::glView.isInitialized) glView.onPause()
        super.onPause()
    }

    private fun shareFile(file: File) {
        try {
            val uri: Uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "모델 공유"))
        } catch (e: Exception) {
            Toast.makeText(this, "공유 실패: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}