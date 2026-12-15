package com.jigu.app

import android.app.Application
import com.jigu.app.data.JiguCalendar

/**
 * 汲古 Application（D-094）。
 *
 * **为什么加**：`JiguCalendar` 是内存单例，需要 `load(context)` 才能查节气。
 * 但本应用是**多入口**的——Activity、WorkManager Worker、Glance Widget 都可能
 * 在「其他入口未运行」时被系统独立唤醒，各自面对一个全新的进程。
 *
 * D-093 已手工在 Widget 和 Worker 里补了 `load()`，但那是**逐个补**，
 * 今后新增任何入口（快捷方式、Tile、通知 action、widget 变体）都可能再次遗漏。
 *
 * `Application.onCreate` 会在**任何入口启动之前**执行一次，在这里初始化，
 * 从根本上消除「忘记 load」这一类问题。
 *
 * 注意：这里只做**轻量、不阻塞**的初始化（calendar.json 仅 13.5KB，毫秒级）。
 * 大库解压仍由 PoemsDb 后台线程负责，不在 onCreate 里碰，避免拖慢冷启动。
 *
 * 命名：不能用 `JiguApp`——`MainActivity.kt:146` 已有同名 Composable 函数，
 * 在 Kotlin 里类与函数同名会报 Conflicting overloads。
 */
class JiguApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        runCatching { JiguCalendar.load(this) }
    }
}
