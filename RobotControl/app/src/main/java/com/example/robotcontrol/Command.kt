package com.example.robotcontrol

import androidx.annotation.StringRes

enum class Command(val code: Char, @StringRes val label: Int) {
    FORWARD('F', R.string.action_forward),
    BACK('B', R.string.action_back),
    LEFT('L', R.string.action_left),
    RIGHT('R', R.string.action_right),
    FORWARD_LEFT('G', R.string.action_forward_left),
    FORWARD_RIGHT('I', R.string.action_forward_right),
    BACK_LEFT('H', R.string.action_back_left),
    BACK_RIGHT('J', R.string.action_back_right),
    STOP('S', R.string.action_stop);

    companion object {

        fun of(fb: Int, lr: Int): Command = when {
            fb > 0 && lr < 0 -> FORWARD_LEFT
            fb > 0 && lr > 0 -> FORWARD_RIGHT
            fb < 0 && lr < 0 -> BACK_LEFT
            fb < 0 && lr > 0 -> BACK_RIGHT
            fb > 0 -> FORWARD
            fb < 0 -> BACK
            lr < 0 -> LEFT
            lr > 0 -> RIGHT
            else -> STOP
        }
    }
}
