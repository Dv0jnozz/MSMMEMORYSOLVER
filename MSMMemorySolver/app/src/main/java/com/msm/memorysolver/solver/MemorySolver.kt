package com.msm.memorysolver.solver

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import com.msm.memorysolver.AppState
import com.msm.memorysolver.automation.AccessibilityAutomationService
import com.msm.memorysolver.vision.GameBoardDetector
import com.msm.memorysolver.vision.MonsterRecognizer

/** Conservative state machine. It waits for face-down transitions before issuing another pair. */
class MemorySolver {
    private val detector = GameBoardDetector()
    private val recognizer = MonsterRecognizer()
    private val handler = Handler(Looper.getMainLooper())
    private var known = HashMap<Int, MonsterRecognizer.Signature>()
    private var matched = HashSet<Int>()
    private var boardKey = ""
    private var pendingMismatchUntil = 0L
    private var lastTapAt = 0L
    private var levelStartedAt = 0L
    private var awaitingNextLevel = false
    private var firstChoice: Int? = null
    private var secondChoice: Int? = null
    // Latch a visible pair so the 180 ms polling loop does not restart its timer forever.
    private var awaitingPairFlipDown = false
    private var busy = false

    fun start() {
        if (AppState.running) return
        clearMemory()
        boardKey = ""
        awaitingNextLevel = false
        levelStartedAt = System.currentTimeMillis()
        AppState.running = true; AppState.level = 1; AppState.pairsFound = 0; AppState.cardsLeft = 0
        AppState.log("Бот запущен. Ожидаю игровое поле…")
        handler.post(loop)
    }
    fun stop() { AppState.running = false; handler.removeCallbacks(loop); clearMemory(); boardKey = ""; awaitingNextLevel = false; AppState.log("Остановлено пользователем") }

    private val loop = object : Runnable {
        override fun run() {
            if (!AppState.running) return
            try { step() } catch (e: Exception) { AppState.log("Ошибка распознавания: ${e.message}") }
            if (AppState.running) handler.postDelayed(this, 180)
        }
    }

    private fun step() {
        val frame = AppState.frameSnapshot() ?: run { AppState.log("Нет кадра экрана — проверьте разрешение захвата"); return }
        try { stepWithFrame(frame) } finally { if (!frame.isRecycled) frame.recycle() }
    }

    private fun stepWithFrame(frame: Bitmap) {
        val board = detector.detect(frame) ?: run { AppState.log("Ищу игровое поле…"); return }
        val key = "${board.columns}x${board.rows}:${board.cards.size}"
        // Re-detect the grid on every stage: level 1 can be 2x2 (4 cards),
        // while the supplied level-9 screenshot appears to contain 50 positions.
        if (key != boardKey) {
            if (awaitingNextLevel && boardKey.isNotEmpty()) {
                AppState.level = (AppState.level + 1).coerceAtMost(9)
                AppState.pairsFound = 0
                clearMemory()
                awaitingNextLevel = false
                AppState.log("Новое поле: ${board.cards.size} карточек (${board.columns}×${board.rows}), уровень ${AppState.level}/9")
            } else if (boardKey.isNotEmpty()) {
                AppState.log("Размер поля обновлён: ${board.cards.size} карточек (${board.columns}×${board.rows})")
            } else {
                AppState.log("Поле обнаружено: ${board.cards.size} карточек (${board.columns}×${board.rows}), уровень ${AppState.level}/9")
            }
            boardKey = key
            levelStartedAt = System.currentTimeMillis()
        }
        val cards = board.cards
        val faceUp = cards.filter { it.faceUp && it.index !in matched }
        AppState.cardsLeft = cards.size - matched.size
        // Learn any visible card. Two copies of a signature are treated as a confirmed pair.
        faceUp.forEach { card ->
            val sig = recognizer.signature(frame, card.bounds) ?: return@forEach
            val old = known[card.index]
            if (old != null) old.release()
            known[card.index] = sig
        }
        if (faceUp.size >= 2) {
            // Do not restart the wait timer on every frame while the same two cards stay open.
            if (!awaitingPairFlipDown) {
                val a = faceUp[0].index; val b = faceUp[1].index
                val sa = known[a]; val sb = known[b]
                if (sa != null && sb != null && recognizer.similar(sa,sb)) {
                    matched.add(a); matched.add(b); AppState.pairsFound = matched.size/2
                    AppState.log("Найдена пара ${AppState.pairsFound}. Жду закрытия карточек…")
                } else {
                    AppState.log("Пара не совпала. Жду, пока карточки закроются…")
                }
                pendingMismatchUntil = System.currentTimeMillis() + AppState.tapDelayMs.coerceAtLeast(450)
                firstChoice = null
                secondChoice = null
                awaitingPairFlipDown = true
            }
            return
        }
        if (faceUp.size == 1) {
            if (System.currentTimeMillis() < pendingMismatchUntil) return
            val visible = faceUp[0].index
            if (firstChoice == null) firstChoice = visible
            if (secondChoice == null) {
                val next = chooseSecond(visible, cards.map { it.index }.toSet())
                if (next != null && canTap() && tapCard(cards.first { it.index == next }, board.width, board.height)) secondChoice = next
            }
            return
        }
        // All cards are face-down. Avoid tapping during the game's flip animation.
        if (System.currentTimeMillis() < pendingMismatchUntil || !canTap()) return
        val available = cards.filter { it.index !in matched }
        if (available.isEmpty()) {
            if (AppState.level < 9) {
                if (!awaitingNextLevel) AppState.log("Все ${cards.size} карточек открыты — ожидаю следующее поле")
                if (System.currentTimeMillis()-levelStartedAt > 1800) {
                    // Advance only after a different board is actually detected.
                    awaitingNextLevel = true
                }
            } else {
                AppState.log("Все пары уровня 9 найдены!")
                stop()
            }
            return
        }
        val pair = findKnownPair(available.map { it.index })
        if (pair != null) {
            if (!tapCard(cards.first { it.index == pair.first }, board.width, board.height)) return
            firstChoice = pair.first
            secondChoice = null
            return
        }
        val unknown = available.firstOrNull { it.index !in known } ?: available.firstOrNull()
        if (unknown != null && tapCard(unknown, board.width, board.height)) firstChoice = unknown.index
    }

    private fun chooseSecond(exclude: Int, valid: Set<Int>): Int? {
        val knownPair = findKnownPair(valid.toList())
        if (knownPair != null) return if (knownPair.first != exclude) knownPair.first else knownPair.second
        return valid.firstOrNull { it != exclude && it !in matched && it !in known }
            ?: valid.firstOrNull { it != exclude && it !in matched }
    }
    private fun findKnownPair(ids: List<Int>): Pair<Int,Int>? {
        for (i in ids.indices) for (j in i+1 until ids.size) {
            val a=ids[i]; val b=ids[j]
            if (a !in matched && b !in matched && known[a] != null && known[b] != null && recognizer.similar(known[a]!!,known[b]!!)) return a to b
        }
        return null
    }
    private fun canTap() = !busy && System.currentTimeMillis()-lastTapAt >= AppState.tapDelayMs.coerceAtLeast(250)
    private fun tapCard(card: GameBoardDetector.Card, width: Int, height: Int): Boolean {
        val x = card.center.x.toFloat() * resourcesScaleX(width)
        val y = card.center.y.toFloat() * resourcesScaleY(height)
        if (!AccessibilityAutomationService.tapScreen(x,y)) {
            AppState.log("Не удалось отправить касание карточки ${card.index+1}; проверьте Accessibility")
            return false
        }
        lastTapAt=System.currentTimeMillis()
        AppState.log("Открываю карточку ${card.index+1}")
        return true
    }
    // MediaProjection bitmap dimensions normally equal physical display dimensions.
    private fun resourcesScaleX(w:Int)=1f
    private fun resourcesScaleY(h:Int)=1f
    private fun clearMemory() {
        known.values.forEach { it.release() }
        known.clear()
        matched.clear()
        firstChoice = null
        secondChoice = null
        pendingMismatchUntil = 0L
        awaitingPairFlipDown = false
    }
}
