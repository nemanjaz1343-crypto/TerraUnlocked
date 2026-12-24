package com.terraunlocked

import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * At most one rollback per process, surviving Activity recreation. All members
 * are used from the main thread; only the rollback itself runs elsewhere.
 */
internal object RestoreRecovery {
    var running=false
        private set
    var failure:Throwable?=null
        private set
    private var listener:(()->Unit)?=null

    fun attach(onFinished:()->Unit) {listener=onFinished}
    fun detach(onFinished:()->Unit) {if(listener===onFinished)listener=null}
    fun clearFailure() {failure=null}

    fun start(context:Context) {
        if(running)return
        running=true
        failure=null
        val app=context.applicationContext
        Thread({
            val result=runCatching{TerraArchive(app).recoverInterruptedRestore()}
            Handler(Looper.getMainLooper()).post {
                running=false
                failure=result.exceptionOrNull()
                failure?.let{android.util.Log.e("TERRA","Pending backup recovery failed",it)}
                listener?.invoke()
            }
        },"terra-restore-recovery").start()
    }
}
