package com.v2ray.ang.dto

import java.io.Serializable

/** Time a new connection needs without and with mux, -1 when it failed. */
data class TuneResult(
    val supported: Boolean,
    val plainMillis: Long = -1,
    val muxMillis: Long = -1,
    val muxChosen: Boolean = false,
) : Serializable {
    companion object {
        /** Mux has to win clearly: sharing one connection also lets one slow download hold up the rest. */
        fun muxIsBetter(plainMillis: Long, muxMillis: Long): Boolean =
            muxMillis >= 0 && (plainMillis < 0 || muxMillis * 100 < plainMillis * 85)
    }
}
