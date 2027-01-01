package org.motivepick.migration

import liquibase.change.custom.CustomTaskChange
import liquibase.database.Database
import liquibase.database.jvm.JdbcConnection
import liquibase.exception.ValidationErrors
import liquibase.resource.ResourceAccessor
import org.motivepick.domain.model.OrderKeys
import java.sql.Connection

/**
 * Gives the tasks the keys in the order of TASK_LIST.ORDERED_TASK_IDS. The tasks of a list missing in the order go
 * after it, the newest first. The scheduled tasks missing in the schedule go after it by the due date.
 */
class OrderKeysMigration : CustomTaskChange {

    override fun execute(database: Database) {
        val connection = (database.connection as JdbcConnection).underlyingConnection
        val lists = connection.query("SELECT ID, USER_ID, TASK_LIST_TYPE, ORDERED_TASK_IDS::TEXT FROM TASK_LIST") {
            TaskList(it.getLong(1), it.getLong(2), it.getString(3), ids(it.getString(4)))
        }
        lists.forEach { list ->
            if (list.type == "SCHEDULE") {
                val scheduled = connection.query("SELECT ID FROM TASK WHERE USER_ID = ? AND DUE_DATE IS NOT NULL ORDER BY DUE_DATE, ID", list.userId) { it.getLong(1) }
                connection.setKeys("SCHEDULE_ORDER_KEY", inOrder(list.orderedIds, scheduled))
            } else {
                val tasks = connection.query("SELECT ID FROM TASK WHERE TASK_LIST_ID = ? ORDER BY ID DESC", list.id) { it.getLong(1) }
                connection.setKeys("ORDER_KEY", inOrder(list.orderedIds, tasks))
            }
        }
    }

    private fun inOrder(orderedIds: List<Long>, ids: List<Long>): List<Long> {
        val present = ids.toSet()
        val ordered = orderedIds.filter { it in present }.distinct()
        return ordered + (ids - ordered.toSet())
    }

    private fun ids(json: String): List<Long> =
        json.trim().removePrefix("[").removeSuffix("]").split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { it.toLong() }

    private fun Connection.setKeys(column: String, ids: List<Long>) {
        prepareStatement("UPDATE TASK SET $column = ? WHERE ID = ?").use { statement ->
            ids.zip(OrderKeys.between(null, null, ids.size)).forEach { (id, key) ->
                statement.setString(1, key)
                statement.setLong(2, id)
                statement.addBatch()
            }
            statement.executeBatch()
        }
    }

    private fun <T> Connection.query(sql: String, vararg params: Any, row: (java.sql.ResultSet) -> T): List<T> =
        prepareStatement(sql).use { statement ->
            params.forEachIndexed { i, param -> statement.setObject(i + 1, param) }
            statement.executeQuery().use { rs -> generateSequence { if (rs.next()) row(rs) else null }.toList() }
        }

    private data class TaskList(val id: Long, val userId: Long, val type: String, val orderedIds: List<Long>)

    override fun getConfirmationMessage() = "The tasks got the order keys"

    override fun setUp() {}

    override fun setFileOpener(resourceAccessor: ResourceAccessor?) {}

    override fun validate(database: Database?) = ValidationErrors()
}
