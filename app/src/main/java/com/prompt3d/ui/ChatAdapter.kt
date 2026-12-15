package com.prompt3d.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.graphics.BitmapFactory
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.prompt3d.R
import com.prompt3d.data.ChatMessage

class ChatAdapter(
    private val onOpenModel: (String) -> Unit,
    private val onOpenImage: (String) -> Unit
) : RecyclerView.Adapter<ChatAdapter.VH>() {

    private val items = mutableListOf<ChatMessage>()

    fun submit(list: List<ChatMessage>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    class VH(
        val root: LinearLayout,
        val card: MaterialCardView,
        val text: TextView,
        val thumb: ImageView,
        val open: MaterialButton,
        val copy: MaterialButton
    ) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(ctx.dp(10), ctx.dp(5), ctx.dp(10), ctx.dp(5))
        }
        val card = MaterialCardView(ctx).apply {
            radius = ctx.dp(18).toFloat()
            cardElevation = ctx.dp(1).toFloat()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(12))
        }
        val text = TextView(ctx).apply {
            textSize = 16f
            maxWidth = (ctx.resources.displayMetrics.widthPixels * 0.76).toInt()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setTextIsSelectable(true)
        }
        val buttonRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = ctx.dp(8)
            layoutParams = lp
        }
        val open = MaterialButton(ctx).apply {
            this.text = "3D 모델 보기"
            visibility = View.GONE
            cornerRadius = ctx.dp(12)
            backgroundTintList = ColorStateList.valueOf(ctx.color(R.color.accent))
            setTextColor(ctx.color(R.color.white))
        }
        val copy = MaterialButton(ctx).apply {
            this.text = "복사"
            visibility = View.GONE
            cornerRadius = ctx.dp(12)
            setTextColor(ctx.color(R.color.primary))
            backgroundTintList = ColorStateList.valueOf(ctx.color(R.color.surface))
            strokeColor = ColorStateList.valueOf(ctx.color(R.color.primary))
            strokeWidth = ctx.dp(1)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.marginStart = ctx.dp(8)
            layoutParams = lp
        }
        val thumb = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            val lp = LinearLayout.LayoutParams(ctx.dp(240), ctx.dp(180))
            lp.topMargin = ctx.dp(8)
            layoutParams = lp
        }
        buttonRow.addView(open)
        buttonRow.addView(copy)
        column.addView(text)
        column.addView(thumb)
        column.addView(buttonRow)
        card.addView(column)
        root.addView(card)
        return VH(root, card, text, thumb, open, copy)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val m = items[position]
        val ctx = holder.root.context
        val isUser = m.role == "user"

        holder.root.gravity = if (isUser) Gravity.END else Gravity.START
        holder.card.setCardBackgroundColor(
            ctx.color(if (isUser) R.color.user_bubble else R.color.assistant_bubble)
        )
        holder.card.strokeWidth = if (isUser) 0 else ctx.dp(1)
        holder.card.strokeColor = ctx.color(R.color.bubble_stroke)
        holder.text.text = m.text.ifBlank { "(빈 메시지)" }
        holder.text.setTextColor(
            ctx.color(if (isUser) R.color.white else R.color.text_primary)
        )

        if (m.modelPath != null) {
            holder.open.visibility = View.VISIBLE
            holder.open.setOnClickListener { onOpenModel(m.modelPath) }
        } else {
            holder.open.visibility = View.GONE
        }

        val thumbPath = m.thumbnailPath
        if (!isUser && thumbPath != null && File(thumbPath).exists()) {
            val bitmap = BitmapFactory.decodeFile(thumbPath)
            if (bitmap != null) {
                holder.thumb.setImageBitmap(bitmap)
                holder.thumb.visibility = View.VISIBLE
                holder.thumb.setOnClickListener { onOpenImage(thumbPath) }
            } else {
                holder.thumb.visibility = View.GONE
            }
        } else {
            holder.thumb.visibility = View.GONE
        }

        if (!isUser) {
            holder.copy.visibility = View.VISIBLE
            holder.copy.setOnClickListener {
                val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE)
                    as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Prompt3D", m.text))
                Toast.makeText(ctx, "메시지를 복사했습니다", Toast.LENGTH_SHORT).show()
            }
        } else {
            holder.copy.visibility = View.GONE
        }
    }

    override fun getItemCount(): Int = items.size
}