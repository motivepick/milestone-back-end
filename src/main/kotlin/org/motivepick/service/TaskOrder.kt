package org.motivepick.service

import org.motivepick.domain.entity.TaskEntity
import org.motivepick.domain.entity.TaskListEntity
import org.motivepick.domain.model.OrderKeys
import org.motivepick.repository.TaskRepository
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Component

/**
 * Places the tasks in their lists and in the schedule by giving them keys between the neighbours' ones, see OrderKeys.
 * The callers lock the user, so the neighbours do not move meanwhile.
 */
@Component
class TaskOrder(private val taskRepository: TaskRepository) {

    /** Puts the task into the list before the task that is at the index now, among the visible ones. */
    fun place(task: TaskEntity, list: TaskListEntity, index: Int) {
        task.taskList = list
        place(task, ListSequence(list.id), index)
    }

    fun prepend(task: TaskEntity, list: TaskListEntity) = place(task, list, 0)

    /** Puts the tasks, in their order, on top of the list. */
    fun prependAll(tasks: List<TaskEntity>, list: TaskListEntity) {
        tasks.forEach { it.taskList = list }
        prependAll(tasks, ListSequence(list.id))
    }

    fun prependToSchedule(task: TaskEntity) = place(task, ScheduleSequence(task.user.id), 0)

    fun prependAllToSchedule(tasks: List<TaskEntity>) = tasks.firstOrNull()?.let { prependAll(tasks, ScheduleSequence(it.user.id)) }

    /**
     * Puts the task between its neighbours in the order the client has. The rest of the client's order is not needed:
     * it may be outdated, the other tasks stay where they are.
     */
    fun placeInSchedule(task: TaskEntity, clientOrder: List<Long>) {
        val sequence = ScheduleSequence(task.user.id)
        val tasks = sequence.all().filter { it.id != task.id }
        val index = clientOrder.indexOf(task.id)
        if (index < 0) return
        val scheduled = tasks.associateBy { it.id }
        val previous = clientOrder.subList(0, index).lastOrNull { it in scheduled }?.let { scheduled[it] }
        val next = clientOrder.subList(index + 1, clientOrder.size).firstOrNull { it in scheduled }?.let { scheduled[it] }
        val at = if (previous != null) tasks.indexOf(previous) + 1 else if (next != null) tasks.indexOf(next) else 0
        place(task, sequence, at)
    }

    private fun place(task: TaskEntity, sequence: Sequence, index: Int) {
        // Just enough of the order to see the neighbours
        var others = sequence.first(index + 2).filter { it.id != task.id }
        if (!ordered(others.take(index + 1).map(sequence::keyOf))) {
            others = rebalance(sequence, task)
        }
        val at = index.coerceIn(0, others.size)
        sequence.setKey(task, OrderKeys.between(others.getOrNull(at - 1)?.let(sequence::keyOf), others.getOrNull(at)?.let(sequence::keyOf)))
    }

    private fun prependAll(tasks: List<TaskEntity>, sequence: Sequence) {
        val moved = tasks.map { it.id }.toSet()
        var first = sequence.first(tasks.size + 1).firstOrNull { it.id !in moved }
        if (first != null && sequence.keyOf(first) == null) {
            first = rebalance(sequence, *tasks.toTypedArray()).firstOrNull()
        }
        tasks.zip(OrderKeys.between(null, first?.let(sequence::keyOf), tasks.size)).forEach { (task, key) -> sequence.setKey(task, key) }
    }

    // Rare: the keys are missing, e.g. of a task made by the previous version, or equal after two devices moved tasks
    private fun rebalance(sequence: Sequence, vararg except: TaskEntity): List<TaskEntity> {
        val ids = except.map { it.id }.toSet()
        val tasks = sequence.all().filter { it.id !in ids }
        tasks.zip(OrderKeys.between(null, null, tasks.size)).forEach { (task, key) -> sequence.setKey(task, key) }
        return tasks
    }

    private fun ordered(keys: List<String?>): Boolean =
        keys.all { it != null && OrderKeys.isValid(it) } && keys.zipWithNext().all { (a, b) -> a!! < b!! }

    private interface Sequence {
        fun first(n: Int): List<TaskEntity>
        fun all(): List<TaskEntity> = first(Int.MAX_VALUE)
        fun keyOf(task: TaskEntity): String?
        fun setKey(task: TaskEntity, key: String)
    }

    private inner class ListSequence(private val listId: Long) : Sequence {
        override fun first(n: Int) = taskRepository.findInOrder(listId, pageOf(n)).content
        override fun keyOf(task: TaskEntity) = task.orderKey
        override fun setKey(task: TaskEntity, key: String) {
            task.orderKey = key
        }
    }

    private inner class ScheduleSequence(private val userId: Long) : Sequence {
        override fun first(n: Int) = taskRepository.findScheduleInOrder(userId, pageOf(n))
        override fun keyOf(task: TaskEntity) = task.scheduleOrderKey
        override fun setKey(task: TaskEntity, key: String) {
            task.scheduleOrderKey = key
        }
    }

    private fun pageOf(n: Int): Pageable = if (n == Int.MAX_VALUE) Pageable.unpaged() else PageRequest.of(0, n)
}
