package com.msm.memorysolver.solver

import android.graphics.Color
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import com.msm.memorysolver.AppState
import com.msm.memorysolver.vision.GameBoardDetector
import com.msm.memorysolver.vision.MonsterRecognizer

/** Passive observer: never injects taps or touch events. */
class MemorySolver {
    private data class SeenCard(
        val position: Int,
        val bounds: RectF,
        val signature: MonsterRecognizer.Signature,
        var paired: Boolean = false
    )

    private val detector = GameBoardDetector()
    private val recognizer = MonsterRecognizer()
    private var roundReader = RoundLevelReader()
    private var lastDetectedRound: Int? = null
    private val handler = Handler(Looper.getMainLooper())
    private val seenCards = ArrayList<SeenCard>()
    private val seenAtPosition = HashMap<Int, SeenCard>()
    private val processedFaceUp = HashSet<Int>()
    private val pendingOpenedAt = HashMap<Int, Long>()
    private val pairedPositions = HashMap<Int, RectF>()
    private val pairedLabels = HashMap<Int, String>()
    private var pairCounter = 0
    private var hasFrameBaseline = false
    private var lastBoardCardCount = 0
    private var lastBoardGeometry: List<RectF> = emptyList()
    private var changedBoardCount = 0
    private var lastStatus = ""

    fun start() {
        if (AppState.running) return
        clearMemory()
        detector.reset()
        roundReader.reset()
        lastDetectedRound = null
        hasFrameBaseline = false
        lastBoardCardCount = 0
        lastBoardGeometry = emptyList()
        AppState.boardDetected = false
        changedBoardCount = 0
        AppState.markers = emptyList()
        AppState.running = true
        AppState.level = 1
        AppState.pairsFound = 0
        AppState.cardsLeft = 0
        AppState.cardsDetected = 0
        AppState.cardsRemembered = 0
        AppState.lastPairDescription = "Пока нет совпадений"
        AppState.log("Наблюдение включено. Открывай карточки сам.")
        handler.post(loop)
    }

    fun stop() {
        AppState.running = false
        handler.removeCallbacks(loop)
        AppState.markers = emptyList()
        AppState.boardDetected = false
        clearMemory()
        detector.reset()
        roundReader.close()
        roundReader = RoundLevelReader()
        lastDetectedRound = null
        AppState.log("Наблюдение остановлено. Нажатия не выполнялись.")
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!AppState.running) return
            try {
                observeFrame()
            } catch (e: Exception) {
                setStatus("Ошибка распознавания: ${e.message}")
            }
            if (AppState.running) handler.postDelayed(this, 60)
        }
    }

    private fun observeFrame() {
        val frame = AppState.frameSnapshot() ?: run {
            setStatus("Нет кадра экрана — проверь разрешение захвата")
            return
        }
        try {
            // Do not trust level text until a real, regular card grid is visible.
            val board = detector.detect(frame) ?: run {
                AppState.boardDetected = false
                AppState.cardsDetected = 0
                AppState.cardsRemembered = 0
                AppState.cardsLeft = 0
                AppState.markers = emptyList()
                setStatus("Игровое поле не найдено. Ожидаю карточки…")
                return
            }
            AppState.boardDetected = true

            val geometry = board.cards.map { card ->
                RectF(card.bounds.x.toFloat(), card.bounds.y.toFloat(),
                    (card.bounds.x + card.bounds.width).toFloat(),
                    (card.bounds.y + card.bounds.height).toFloat())
            }
            if (lastBoardGeometry.isNotEmpty() && !sameBoardGeometry(lastBoardGeometry, geometry)) {
                clearMemory()
                hasFrameBaseline = false
                AppState.markers = emptyList()
                setStatus("Раскладка изменилась. Сбрасываю данные прошлого уровня.")
            }
            lastBoardGeometry = geometry

            roundReader.scan(frame) { detectedRound ->
                val previousRound = lastDetectedRound
                lastDetectedRound = detectedRound
                if (previousRound == null) {
                    AppState.level = detectedRound
                    setStatus("Игровое поле подтверждено. Уровень $detectedRound/9.")
                } else if (detectedRound != previousRound) {
                    clearMemory()
                    detector.reset()
                    hasFrameBaseline = false
                    lastBoardCardCount = 0
                    changedBoardCount = 0
                    AppState.markers = emptyList()
                    AppState.level = detectedRound
                    AppState.lastPairDescription = "Пока нет совпадений"
                    AppState.cardsDetected = 0
                    AppState.cardsRemembered = 0
                    setStatus("Новый уровень $detectedRound/9. Повторно ищу поле.")
                }
            }

            // Fallback round transition: if OCR misses the header, a new level's
            // different card count must still clear stale counters and pair markers.
            val count = board.cards.size
            if (lastBoardCardCount == 0) {
                lastBoardCardCount = count
            } else if (count != lastBoardCardCount) {
                changedBoardCount++
                if (changedBoardCount >= 4) {
                    val previousCount = lastBoardCardCount
                    lastBoardCardCount = count
                    changedBoardCount = 0
                    if (lastDetectedRound == null || AppState.level <= lastDetectedRound!!) {
                        AppState.level = (AppState.level + 1).coerceAtMost(9)
                    }
                    lastDetectedRound = AppState.level
                    clearMemory()
                    hasFrameBaseline = false
                    AppState.markers = emptyList()
                    AppState.cardsDetected = count
                    setStatus("Обнаружено новое поле: $previousCount → $count карточек. Статистика сброшена.")
                    return
                }
            } else {
                changedBoardCount = 0
            }

            AppState.cardsDetected = board.cards.size
            val currentlyFaceUp = board.cards.filter { it.faceUp }.map { it.index }.toHashSet()

            // The first detected frame is only a baseline. Do not treat cards that
            // were already classified face-up at startup as newly opened by the player.
            if (!hasFrameBaseline) {
                processedFaceUp.addAll(currentlyFaceUp)
                hasFrameBaseline = true
                setStatus("Поле найдено. Нажми первую карточку — начну запоминать.")
                return
            }

            // A face-down board alone is not treated as a new round.

            var pairFoundThisFrame = false
            var cardRememberedThisFrame = false
            for (card in board.cards) {
                if (!card.faceUp) {
                    pendingOpenedAt.remove(card.index)
                    processedFaceUp.remove(card.index)
                    continue
                }
                if (card.index in processedFaceUp) continue

                // Wait for the flip animation to settle before sampling the monster icon.
                val now = android.os.SystemClock.elapsedRealtime()
                val openedAt = pendingOpenedAt.getOrPut(card.index) { now }
                if (now - openedAt < 220L) continue

                val signature = recognizer.signature(frame, card.bounds)
                if (signature == null) {
                    pendingOpenedAt[card.index] = now - 250L
                    continue
                }
                pendingOpenedAt.remove(card.index)
                processedFaceUp.add(card.index)
                val oldAtPosition = seenAtPosition[card.index]

                if (oldAtPosition != null && recognizer.similar(oldAtPosition.signature, signature)) {
                    signature.release()
                    continue
                }

                if (oldAtPosition != null) {
                    seenCards.remove(oldAtPosition)
                    seenAtPosition.remove(card.index)
                    pairedPositions.remove(card.index)
                    pairedLabels.remove(card.index)
                    oldAtPosition.signature.release()
                }

                val match = seenCards.firstOrNull { previous ->
                    !previous.paired &&
                        previous.position != card.index &&
                        recognizer.similar(previous.signature, signature)
                }

                if (match != null) {
                    match.paired = true
                    val currentBounds = RectF(
                        card.bounds.x.toFloat(),
                        card.bounds.y.toFloat(),
                        (card.bounds.x + card.bounds.width).toFloat(),
                        (card.bounds.y + card.bounds.height).toFloat()
                    )
                    val label = "ПАРА ${++pairCounter}"
                    pairedPositions[match.position] = RectF(match.bounds)
                    pairedPositions[card.index] = currentBounds
                    pairedLabels[match.position] = "$label · 1"
                    pairedLabels[card.index] = "$label · 2"
                    AppState.lastPairDescription = "$label: карточки ${match.position + 1} и ${card.index + 1}"
                    signature.release()
                    AppState.pairsFound = pairCounter
                    setStatus("Найдена ${label.lowercase()}: карточки ${match.position + 1} и ${card.index + 1}. Обе отмечены.")
                    pairFoundThisFrame = true
                } else {
                    val bounds = RectF(
                        card.bounds.x.toFloat(),
                        card.bounds.y.toFloat(),
                        (card.bounds.x + card.bounds.width).toFloat(),
                        (card.bounds.y + card.bounds.height).toFloat()
                    )
                    val seen = SeenCard(card.index, bounds, signature)
                    seenCards.add(seen)
                    seenAtPosition[card.index] = seen
                    cardRememberedThisFrame = true
                    setStatus("Запомнил изображение карточки ${card.index + 1}. Всего запомнено: ${seenAtPosition.size}.")
                }
            }

            AppState.markers = pairedPositions.map { (position, bounds) ->
                AppState.CardMarker(RectF(bounds), Color.GREEN, pairedLabels[position] ?: "ПАРА")
            }
            AppState.cardsRemembered = seenAtPosition.size
            AppState.cardsLeft = (board.cards.size - pairedPositions.size).coerceAtLeast(0)
            // Keep the match notification visible; the generic status used to
            // overwrite it in the same frame, making successful matches invisible.
            if (!pairFoundThisFrame && !cardRememberedThisFrame) {
                if (pairedPositions.isEmpty()) {
                    setStatus("Запомнено карточек: ${seenCards.size}. Совпадений пока нет.")
                } else {
                    setStatus("Найдено пар: ${pairCounter}. Остальные карточки запоминаю.")
                }
            }
        } finally {
            if (!frame.isRecycled) frame.recycle()
        }
    }

    private fun sameBoardGeometry(old: List<RectF>, fresh: List<RectF>): Boolean {
        if (old.size != fresh.size || old.isEmpty()) return false
        val widths = old.map { it.width() }.sorted()
        val reference = widths[widths.size / 2].coerceAtLeast(1f)
        return old.indices.all { i ->
            val a = old[i]
            val b = fresh[i]
            kotlin.math.abs(a.centerX() - b.centerX()) <= reference * 0.18f &&
                kotlin.math.abs(a.centerY() - b.centerY()) <= reference * 0.18f &&
                kotlin.math.abs(a.width() - b.width()) <= reference * 0.18f &&
                kotlin.math.abs(a.height() - b.height()) <= reference * 0.18f
        }
    }

    private fun setStatus(message: String) {
        if (message != lastStatus) {
            lastStatus = message
            AppState.log(message)
        }
    }

    private fun clearMemory() {
        seenCards.forEach { it.signature.release() }
        seenCards.clear()
        seenAtPosition.clear()
        processedFaceUp.clear()
        pendingOpenedAt.clear()
        pairedPositions.clear()
        pairedLabels.clear()
        pairCounter = 0
        AppState.pairsFound = 0
        AppState.cardsRemembered = 0
        AppState.cardsLeft = 0
        AppState.lastPairDescription = "Пока нет совпадений"
    }
}
