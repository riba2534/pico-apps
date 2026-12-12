package com.riba2534.lanternlanes

import android.content.Context
import androidx.compose.runtime.Composable

internal fun createSession(context: Context): Session = Session(context)

@Composable
internal fun AdditionalControls(@Suppress("UNUSED_PARAMETER") session: Session) = Unit
