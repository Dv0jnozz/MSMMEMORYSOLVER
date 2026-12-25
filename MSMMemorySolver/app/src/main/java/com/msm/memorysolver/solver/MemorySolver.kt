package com.msm.memorysolver.solver

import android.graphics.Color
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import com.msm.memorysolver.AppState
import com.msm.memorysolver.vision.GameBoardDetector
import com.msm.memorysolver.vision.MonsterRecognizer

/**
 * Passive memory mode. It never sends touch events and never calls AccessibilityService.
 * The player flips cards; this class learns visible monsters and keeps colored position marks.
 */
class MemorySolver {
    private data class MonsterIdentity(
        val id: Int,
        val signature: MonsterRecognizer.Signature,
        val color: Int
    )

    private val detector = GameBoardDetector()
    private val recognizer = MonsterRecognizer()
    private val handler = Handler(Looper.getMainLooper())
    private val identities = ArrayList<MonsterIdentity>()
    private val identityAtPosition = HashMap<Int, Int>()
    private val faceUpLastFrame = HashSet<Int>()
    private var boardGeometry = ""
    private var lastStatus = ""

    fun start() {
        if (AppState.running) return
        releaseMemory()
        detector.reset()
        boardGeometry = ""
        AppState.markers = emptyList()
        AppState.running = true
        AppState.level = 1
        AppState.pairsFound = 0
        AppState.cardsLeft = 0
        AppState.log("Режим наблюдения включён. Открывай карточки сам.")
        handler.post(loop)
    }

    fun stop() {
        AppState.running = false
        handler.removeCallbacks(loop)
        AppState.markers = emptyList()
        releaseMemory()
        detector.reset()
        boardGeometry = ""
        AppState.log("Наблюдение остановлено. Нажатия не выполнялись.")
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!AppState.running) return
            try {
                observeFrame()
            } catch (e: Exception) {
                AppState.log("Ошибка распознавания: ${e.message}")
            }
            if (AppState.running) handler.postDelayed(this, 260)
        }
    }

    private fun observeFrame() {
        val frame = AppState.frameSnapshot() ?: run {
            setStatus("Нет кадра экрана — проверь разрешение захвата")
            return
        }
        try {
            val board = detector.detect(frame) ?: run {
                setStatus("Ищу карточки на экране…")
                return
            }

            val geometry = board.cards.joinToString("|") {
                "${it.bounds.x},${it.bounds.y},${it.bounds.width},${it.bounds.height}"
            }
            if (boardGeometry.isNotEmpty() && geometry != boardGeometry) {
                identityAtPosition.clear()
                faceUpLastFrame.clear()
                AppState.level = (AppState.level + 1).coerceAtMost(9)
                AppState.markers = emptyList()
                setStatus("Обнаружена новая раскладка. Запоминаю карточки заново.")
            }
            boardGeometry = geometry

            val currentlyFaceUp = board.cards.filter { it.faceUp }.map { it.index }.toHashSet()
            for (card in board.cards) {
                // Learn on each real face-down -> face-up transition, including on a reused board slot.
                if (!card.faceUp || card.index in faceUpLastFrame) continue
                val signature = recognizer.signature(frame, card.bounds) ?: continue
                val previousId = identityAtPosition[card.index]
                val previousIdentity = previousId?.let { identities.getOrNull(it) }
                if (previousIdentity != null && recognizer.similar(previousIdentity.signature, signature)) {
                    signature.release()
                    continue
                }
                val match = identities.firstOrNull { recognizer.similar(it.signature, signature) }
                if (match != null) {
                    identityAtPosition[card.index] = match.id
                    signature.release()
                } else {
                    val id = identities.size
                    val color = colorFor(id)
                    identities.add(MonsterIdentity(id, signature, color))
                    identityAtPosition[card.index] = id
                }
            }
            faceUpLastFrame.clear()
            faceUpLastFrame.addAll(currentlyFaceUp)

            val markers = board.cards.mapNotNull { card ->
                val identityId = identityAtPosition[card.index] ?: return@mapNotNull null
                val identity = identities.getOrNull(identityId) ?: return@mapNotNull null
                AppState.CardMarker(
                    RectF(
                        card.bounds.x.toFloat(),
                        card.bounds.y.toFloat(),
                        (card.bounds.x + card.bounds.width).toFloat(),
                        (card.bounds.y + card.bounds.height).toFloat()
                    ),
                    identity.color,
                    "Монстр ${identity.id + 1}"
                )
            }
            AppState.markers = markers
            val distinctCards = identityAtPosition.size
            val paired = identityAtPosition.values.groupingBy { it }.eachCount().values.sumOf { it / 2 }
            AppState.pairsFound = paired
            AppState.cardsLeft = (board.cards.size - distinctCards).coerceAtLeast(0)
            setStatus(
                "Уровень ${AppState.level}/9 · изучено видов: ${identities.size} · " +
                    "помечено карточек: $distinctCards из ${board.cards.size}"
            )
        } finally {
            if (!frame.isRecycled) frame.recycle()
        }
    }

    private fun colorFor(index: Int): Int {
        // Golden-angle hue spacing avoids adjacent colors looking alike.
        val hue = (index * 137.508f) % 360f
        val saturation = if (index % 2 == 0) 0.92f else 0.68f
        val value = if (index % 3 == 0) 1.0f else 0.94f
        return Color.HSVToColor(floatArrayOf(hue, saturation, value))
    }

    private fun setStatus(message: String) {
        if (message != lastStatus) {
            lastStatus = message
            AppState.log(message)
        }
    }

    private fun releaseMemory() {
        identities.forEach { it.signature.release() }
        identities.clear()
        identityAtPosition.clear()
        faceUpLastFrame.clear()
    }
}
