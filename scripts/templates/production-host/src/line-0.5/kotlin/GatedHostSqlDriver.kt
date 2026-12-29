/*
 * A held app's statements to the guests' database, held as its other calls out are (CallGates.kt). A release that loads while an
 * older one shows, and that is kept for the next start (EarlyStart.kt), runs its first code now: what that code would write to the
 * database the older one is using waits until it shows, and fails, not run, when it is dropped. The guests' key-value storage is in the
 * same database (SqlHostStorage.kt) and is given this one too. The SAME file is in the Android and the iOS host.
 */
package @@PACKAGE@@

import dev.keliver.portal.sql.HostSqlDriver
import dev.keliver.portal.sql.SqlRows
import dev.keliver.portal.sql.SqlStatement

/** HostSqlDriver for one app: [delegate]'s, once [gate] is open. */
internal class GatedHostSqlDriver(private val delegate: HostSqlDriver, private val gate: CallGate) : HostSqlDriver {
  override suspend fun execute(sql: String, args: List<String?>): SqlRows {
    if (!gate.await()) throw IllegalStateException("HostSqlDriver refused: $DROPPED_CALL")
    return delegate.execute(sql, args)
  }

  override suspend fun executeBatch(statements: List<SqlStatement>): SqlRows {
    if (!gate.await()) throw IllegalStateException("HostSqlDriver refused: $DROPPED_CALL")
    return delegate.executeBatch(statements)
  }
}
