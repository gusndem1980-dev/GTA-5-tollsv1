package com.gusndem.gta5tools.oiv

/** Storage/permission ordering is testable without an Android document provider. */
internal class OivDirectorySelection<T : Any>(
    private val read: () -> T?,
    private val write: (T) -> Boolean,
    private val checkStack: (T) -> Unit,
    private val takePermission: (T) -> Unit,
    private val checkAccess: (T) -> Unit
) {
    /** Reuse a valid saved grant; do not grant new access or rewrite settings at startup. */
    fun restore(): T? = read()?.also { validate(it) }

    /** Never remember a different or inaccessible directory over the previous selection. */
    fun select(value: T): T {
        checkStack(value)
        takePermission(value)
        checkAccess(value)
        require(write(value)) { "Could not save game directory" }
        return value
    }

    /** A restored selection must still match the current mod stack and be accessible. */
    fun validate(value: T) {
        checkStack(value)
        checkAccess(value)
    }
}
