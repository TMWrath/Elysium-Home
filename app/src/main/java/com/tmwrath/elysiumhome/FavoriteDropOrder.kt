package com.tmwrath.elysiumhome

internal object FavoriteDropOrder {
    fun move(stored:List<String>,visible:List<String>,source:String,target:String):List<String>? {
        if(source==target || source !in visible || target !in visible || visible.distinct().size!=visible.size || !stored.containsAll(visible)) return null
        val next=visible.toMutableList(); val index=next.indexOf(target); next.remove(source); next.add(index,source)
        val it=next.iterator(); return stored.map { key -> if(key in visible) it.next() else key }
    }
}
