package org.motivepick.domain.view

import com.fasterxml.jackson.annotation.JsonCreator
import java.time.LocalDateTime
import java.util.UUID

data class CreateTaskRequest @JsonCreator constructor(val name: String) {

    var description: String? = null
    var dueDate: LocalDateTime? = null

    // A client that works offline gives the task its ID itself
    var uuid: UUID? = null
}
