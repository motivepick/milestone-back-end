package org.motivepick

import org.dbunit.dataset.datatype.DataType
import org.dbunit.ext.postgresql.PostgresqlDataTypeFactory

internal class PostgresDataTypeFactory : PostgresqlDataTypeFactory() {
    override fun createDataType(sqlType: Int, sqlTypeName: String, tableName: String?, columnName: String?): DataType? =
        if (sqlTypeName == "json" || sqlTypeName == "jsonb") JsonDataType(sqlTypeName)
        else super.createDataType(sqlType, sqlTypeName, tableName, columnName)
}
