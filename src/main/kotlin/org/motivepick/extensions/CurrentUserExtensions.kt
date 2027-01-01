package org.motivepick.extensions

import org.motivepick.domain.entity.TaskEntity
import org.motivepick.security.CurrentUser
import org.motivepick.security.UserNotAuthorizedException

internal object CurrentUserExtensions {

    internal fun CurrentUser.owns(task: TaskEntity): Boolean =
        task.user.accountId == this.getAccountId()

    internal fun CurrentUser.checkOwns(task: TaskEntity): TaskEntity =
        if (owns(task)) task else throw UserNotAuthorizedException("The user does not own the task")
}
