package org.battlo.freegrilly.ui

import androidx.annotation.StringRes
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserMessages @Inject constructor() {
    private val pending = Channel<Int>(Channel.BUFFERED)
    val messages = pending.receiveAsFlow()

    fun show(@StringRes message: Int) {
        pending.trySend(message)
    }
}
