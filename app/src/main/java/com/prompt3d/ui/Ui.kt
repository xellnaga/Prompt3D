package com.prompt3d.ui

import android.content.Context
import androidx.core.content.ContextCompat

fun Context.dp(value: Int): Int = (resources.displayMetrics.density * value).toInt()

fun Context.color(resId: Int): Int = ContextCompat.getColor(this, resId)