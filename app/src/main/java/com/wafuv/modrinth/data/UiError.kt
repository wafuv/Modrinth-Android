package com.wafuv.modrinth.data

import androidx.annotation.StringRes

/**
 * A failure whose text is shown to the person using the app. It carries a string resource and its
 * format arguments instead of an English sentence, so the message follows the language in use when it
 * is displayed.
 */
class UiError(@param:StringRes @get:StringRes val res: Int, vararg val args: Any) :
    IllegalArgumentException("UiError($res)")
