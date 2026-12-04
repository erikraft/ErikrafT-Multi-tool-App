package com.erikraft.tool

interface Spammer {
    fun isSpamming(): Boolean
    fun start()
    fun stop()
    fun setBlinkRunnable(runnable: Runnable?)
    fun getBlinkRunnable(): Runnable?
}
