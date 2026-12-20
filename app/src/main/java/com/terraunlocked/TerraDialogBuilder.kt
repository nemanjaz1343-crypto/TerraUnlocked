package com.terraunlocked

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/**
 * One native dialog renderer for Terra's choices, confirmations, forms and
 * messages. It retains Android's list selection, keyboard and button callbacks.
 * Styling on decor attachment avoids replacing the callers' onShow listeners.
 */
internal class TerraDialogBuilder(
    private val hostContext:Context, private val transparency:Int
):AlertDialog.Builder(hostContext,android.R.style.Theme_Material_Dialog_Alert) {
    override fun create():AlertDialog {
        val dialog=super.create()
        val window=dialog.window ?: return dialog
        val decor=window.decorView
        val density=hostContext.resources.displayMetrics.density
        fun dp(value:Int)=(value*density+.5f).toInt()
        fun style() {
            if(!dialog.isShowing)return
            val palette=ExpeditionThemes.current
            window.setBackgroundDrawable(KitChrome.panel(palette,dp(26).toFloat(),transparency))
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(.20f)
            val screen=hostContext.resources.displayMetrics.widthPixels
            window.setLayout(minOf(dp(420),screen-dp(32)).coerceAtLeast(1),
                WindowManager.LayoutParams.WRAP_CONTENT)
            decor.clipToOutline=true
            fun systemView(name:String):View? {
                val id=hostContext.resources.getIdentifier(name,"id","android")
                return if(id==0)null else window.findViewById<View>(id)
            }
            // Android's alert controller may paint rectangular panel backgrounds.
            // Remove only the framework containers, not custom form content.
            listOf("parentPanel","topPanel","contentPanel","buttonPanel","customPanel")
                .forEach {systemView(it)?.background=null}
            (systemView("alertTitle") as? TextView)?.apply {
                textSize=20f;setTextColor(palette.light)
                typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            }
            dialog.findViewById<TextView>(android.R.id.message)?.apply {
                textSize=14f;setTextColor(palette.light);setLineSpacing(dp(3).toFloat(),1f)
            }
            dialog.listView?.apply {
                background=null
                divider=ColorDrawable((palette.muted and 0x00ffffff) or 0x26000000)
                dividerHeight=dp(1)
                setSelector(RippleDrawable(ColorStateList.valueOf(0x28ffffff),null,ColorDrawable(Color.WHITE)))
                val list=this
                val styled=java.util.WeakHashMap<TextView,Boolean>()
                fun styleRows() {
                    for(i in 0 until list.childCount) {
                        val row=list.getChildAt(i)
                        val text=(row as? TextView) ?: row.findViewById<TextView>(android.R.id.text1)
                        if(text!=null && styled.put(text,true)==null)text.apply {
                            textSize=15f
                            setTextColor(palette.light)
                            minHeight=dp(52)
                            setSingleLine(false)
                            maxLines=4
                            ellipsize=android.text.TextUtils.TruncateAt.END
                            layoutParams?.let{it.height=android.view.ViewGroup.LayoutParams.WRAP_CONTENT;layoutParams=it}
                            typeface=Typeface.create("sans-serif",Typeface.NORMAL)
                        }
                    }
                }
                addOnLayoutChangeListener {_,_,_,_,_,_,_,_,_->styleRows()}
                styleRows()
            }
            listOf(AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL).forEach {id->
                dialog.getButton(id)?.apply {
                    isAllCaps=false
                    textSize=13f
                    minHeight=dp(48)
                    setTextColor(if(id==AlertDialog.BUTTON_POSITIVE)palette.accent else palette.light)
                    background=RippleDrawable(ColorStateList.valueOf(0x24ffffff),
                        KitChrome.capsule(palette,id==AlertDialog.BUTTON_POSITIVE,dp(14).toFloat()),null)
                }
            }
        }
        decor.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener{
            override fun onViewAttachedToWindow(v:View){v.post{style()}}
            override fun onViewDetachedFromWindow(v:View){}
        })
        if(decor.isAttachedToWindow)decor.post{style()}
        return dialog
    }
}
