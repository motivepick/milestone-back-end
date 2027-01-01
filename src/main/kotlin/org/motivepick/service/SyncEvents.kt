package org.motivepick.service

import org.motivepick.domain.model.ChangesCommitted
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.context.event.EventListener
import org.springframework.http.MediaType.APPLICATION_JSON
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.event
import java.io.IOException
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Tells the open clients of a user the number of the user's last change, so they pull the changes at once. Only a
 * signal: a client that missed one pulls anyway when it connects again. The back end runs as one instance, so the
 * clients are kept in memory.
 */
@Component
class SyncEvents {

    companion object {
        // The browser connects again by itself, so a connection lost without a notice does not stay forever
        val TIMEOUT: Duration = Duration.ofMinutes(15)
    }

    private val logger: Logger = LoggerFactory.getLogger(SyncEvents::class.java)

    private val clients = ConcurrentHashMap<Long, MutableSet<SseEmitter>>()

    fun subscribe(userId: Long, currentSeq: () -> Long): SseEmitter {
        val emitter = SseEmitter(TIMEOUT.toMillis())
        val remove = Runnable { clients.computeIfPresent(userId) { _, it -> it.remove(emitter); it.ifEmpty { null } } }
        emitter.onCompletion(remove)
        emitter.onTimeout(remove)
        emitter.onError { remove.run() }
        clients.computeIfAbsent(userId) { CopyOnWriteArraySet() }.add(emitter)
        // Read after the client is added, so a change committed meanwhile is not missed
        send(emitter, currentSeq())
        return emitter
    }

    @EventListener
    fun onChangesCommitted(event: ChangesCommitted) {
        clients[event.userId]?.forEach { send(it, event.seq) }
    }

    // Azure closes a connection that sends nothing for 4 minutes, and a comment shows the clients that went away
    @Scheduled(fixedRate = 30_000)
    fun ping() {
        clients.values.forEach { emitters -> emitters.forEach { send(it) { it.comment("ping") } } }
    }

    private fun send(emitter: SseEmitter, seq: Long) = send(emitter) { it.data(mapOf("seq" to seq), APPLICATION_JSON) }

    private fun send(emitter: SseEmitter, build: (SseEmitter.SseEventBuilder) -> SseEmitter.SseEventBuilder) {
        try {
            emitter.send(build(event()))
        } catch (e: IOException) {
            logger.debug("A client of the sync events went away", e)
            emitter.completeWithError(e)
        } catch (e: IllegalStateException) {
            logger.debug("A client of the sync events is already closed", e)
        }
    }
}
