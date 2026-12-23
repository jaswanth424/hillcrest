package com.lottogroup.app649.data

import android.content.Context
import com.lottogroup.app649.domain.DrawCsv
import com.lottogroup.app649.domain.Lotteries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Every Lotto 6/49 draw since 1982. The list comes with the app as one file (shared with the web app:
 * web/public/data), so it costs no Firestore reads. A draw the admin saved replaces the built-in one.
 */
object OldDraws {
    suspend fun load(context: Context): List<WinningRecord> = withContext(Dispatchers.IO) {
        val lottery = Lotteries.L649
        val text = context.assets.open("lotto649-history.csv").bufferedReader().use { it.readText() }
        val draws = DrawCsv.parse(text, lottery).draws
        check(draws.size >= 4000) { "The list of past draws couldn't be read." }
        draws.map { WinningRecord("old-${it.drawDate}", it.drawDate, it.numbers, it.bonus, it.goldenBall, it.encore, lottery.id, builtIn = true) }
    }

    /** Saved draws plus the built-in ones whose date isn't saved, newest first. */
    fun merge(saved: List<WinningRecord>, old: List<WinningRecord>): List<WinningRecord> {
        val have = saved.filter { it.lottery == Lotteries.L649.id }.map { it.drawDate }.toSet()
        return (saved + old.filter { it.drawDate !in have }).sortedByDescending { it.drawDate }
    }
}
