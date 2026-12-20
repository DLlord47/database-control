package db.exception

open class DbException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

class NotFoundException(
    val entity: String,
    val entityId: Any,
    cause: Throwable? = null,
) : DbException("$entity not found: $entityId", cause)

class DuplicateEmailException(
    val email: String,
    cause: Throwable? = null,
) : DbException("User with email '$email' already exists", cause)

class AlreadyWrittenOffException(
    val equipmentId: Any,
    cause: Throwable? = null,
) : DbException("Equipment is already written off: $equipmentId", cause)

class AccessDeniedException(
    message: String,
) : DbException(message)

class DataIntegrityException(
    message: String,
    cause: Throwable? = null,
) : DbException(message, cause)

class DatabaseOperationException(
    message: String,
    cause: Throwable? = null,
) : DbException(message, cause)
