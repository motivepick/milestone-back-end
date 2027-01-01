package org.motivepick

import org.dbunit.dataset.datatype.AbstractDataType
import org.postgresql.util.PGobject
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

internal class JsonDataType(private val sqlTypeName: String) : AbstractDataType(sqlTypeName, Types.OTHER, String::class.java, false) {

    override fun typeCast(value: Any): Any = value.toString()

    override fun getSqlValue(column: Int, resultSet: ResultSet): Any = resultSet.getString(column)

    override fun setSqlValue(value: Any, column: Int, statement: PreparedStatement) {
        statement.setObject(column, PGobject().also {
            it.type = sqlTypeName
            it.value = value.toString()
        })
    }
}
