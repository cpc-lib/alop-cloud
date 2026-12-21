package com.company.alop.framework.outbox;

import com.company.alop.framework.common.messaging.InternalEventContext;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.common.error.BusinessException;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

class JdbcOutboxStoreTest {
    private static final InternalEventContext INTERNAL = context("alop-tenant");
    private final JdbcOutboxStore store = new JdbcOutboxStore();

    @Test
    void internalEnqueueUsesExplicitTransactionWithoutMembershipContext() throws Exception {
        Map<Integer, Object> parameters = new HashMap<>();
        Connection connection = connection(false, parameters);
        OutboxEvent event = event(42);

        store.enqueue(connection, INTERNAL, "alop-tenant", event);

        assertEquals(event.id(), parameters.get(1));
        assertEquals(42L, parameters.get(2));
        assertEquals(event.eventId(), parameters.get(3));
    }

    @Test
    void internalEnqueueRequiresTransactionAndValidEventTenant() {
        assertThrows(IllegalStateException.class,
                () -> store.enqueue(connection(true, new HashMap<>()), INTERNAL, "alop-tenant", event(42)));
        assertThrows(IllegalArgumentException.class,
                () -> event(0));
    }

    @Test
    void internalEnqueueRejectsWrongAllowlistedServiceBeforeInsert() {
        Map<Integer, Object> parameters = new HashMap<>();

        assertThrows(IllegalArgumentException.class,
                () -> store.enqueue(connection(false, parameters), context("alop-iam"),
                        "alop-tenant", event(42)));

        assertTrue(parameters.isEmpty());
        assertThrows(NoSuchMethodException.class, () -> JdbcOutboxStore.class.getMethod(
                "enqueue", Connection.class, InternalEventContext.class, OutboxEvent.class));
    }

    @Test
    void internalEnqueueValidatesContextAndPropagatesSqlFailure() {
        assertThrows(NullPointerException.class,
                () -> store.enqueue(connection(false, new HashMap<>()), INTERNAL, "alop-tenant", null));
        assertThrows(NullPointerException.class,
                () -> store.enqueue(connection(false, new HashMap<>()),
                        (InternalEventContext) null, "alop-tenant", event(42)));

        Map<Integer, Object> parameters = new HashMap<>();
        assertThrows(SQLException.class,
                () -> store.enqueue(connection(false, parameters,
                        new SQLException("insert failed")), INTERNAL, "alop-tenant", event(42)));
        assertTrue(parameters.containsKey(1), "valid event reached JDBC binding before SQL failure");
    }

    @Test
    void markDeadKeepsPrimaryWhenSavepointRollbackFails() {
        JdbcOutboxStore.Claim claim = new JdbcOutboxStore.Claim(
                1, 42, "event", "type", "1", "{}", 0, "claim");
        SQLException primary = new SQLException("transition failure");
        SQLException rollbackFailure = new SQLException("rollback failure");

        SQLException failure = assertThrows(SQLException.class,
                () -> store.markDead(connection(false, new HashMap<>(), primary, rollbackFailure),
                        claim, 2, "ERROR", "failure"));

        assertSame(primary, failure);
        assertEquals(1, failure.getSuppressed().length);
        assertSame(rollbackFailure, failure.getSuppressed()[0]);
    }

    @Test
    void markDeadKeepsRuntimePrimaryWhenRollbackAlsoThrowsRuntimeException() {
        JdbcOutboxStore.Claim claim = new JdbcOutboxStore.Claim(
                1, 42, "event", "type", "1", "{}", 0, "claim");
        IllegalStateException primary = new IllegalStateException("transition failed");
        IllegalStateException rollbackFailure = new IllegalStateException("rollback failed");

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> store.markDead(connection(false, new HashMap<>(), primary, rollbackFailure),
                        claim, 2, "ERROR", "failure"));

        assertSame(primary, failure);
        assertEquals(List.of(rollbackFailure), List.of(failure.getSuppressed()));
    }

    @Test
    void ordinaryEnqueueStillRejectsMismatchedTenant() {
        TenantContext user = new TenantContext(7, 70, 700);

        assertThrows(BusinessException.class,
                () -> store.enqueue(connection(false, new HashMap<>()), user, event(42)));
    }

    @Test
    void claimUsesOptimisticCasWithoutForUpdateAndSkipsContendedRows() throws Exception {
        List<String> executedSql = new ArrayList<>();
        AtomicInteger rowCursor = new AtomicInteger(0);
        AtomicInteger updateCursor = new AtomicInteger(0);
        String[] columns = {"id", "tenant_id", "event_id", "event_type", "event_version",
                "payload_json", "retry_count"};

        ResultSetMetaData metaData = (ResultSetMetaData) Proxy.newProxyInstance(
                JdbcOutboxStoreTest.class.getClassLoader(), new Class<?>[]{ResultSetMetaData.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getColumnCount" -> columns.length;
                    case "getColumnLabel", "getColumnName" -> columns[(int) args[0] - 1];
                    case "getColumnType" -> ((int) args[0] <= 2 || (int) args[0] == 7)
                            ? Types.BIGINT : Types.VARCHAR;
                    case "getColumnClassName" -> ((int) args[0] <= 2 || (int) args[0] == 7)
                            ? "java.lang.Long" : "java.lang.String";
                    default -> defaultValue(method.getReturnType());
                });

        ResultSet rs = (ResultSet) Proxy.newProxyInstance(
                JdbcOutboxStoreTest.class.getClassLoader(), new Class<?>[]{ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMetaData" -> metaData;
                    case "next" -> rowCursor.getAndIncrement() < 2;
                    case "getLong" -> columnIndex(args[0]) == 1 ? (100L + rowCursor.get()) : 42L;
                    case "getString" -> "val-" + rowCursor.get() + "-" + columnIndex(args[0]);
                    case "getInt" -> 0;
                    case "wasNull" -> false;
                    default -> defaultValue(method.getReturnType());
                });

        Connection conn = (Connection) Proxy.newProxyInstance(
                JdbcOutboxStoreTest.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getAutoCommit")) return false;
                    if (method.getName().equals("prepareStatement")) {
                        executedSql.add((String) args[0]);
                        return (PreparedStatement) Proxy.newProxyInstance(
                                JdbcOutboxStoreTest.class.getClassLoader(), new Class<?>[]{PreparedStatement.class},
                                (p, m, a) -> switch (m.getName()) {
                                    case "execute", "executeQuery" -> true;
                                    case "getResultSet" -> rs;
                                    case "getUpdateCount" -> updateCursor.getAndIncrement() == 0 ? 0 : 1;
                                    // First row contended (0 rows updated), second row won (1 row updated)
                                    case "executeUpdate" -> updateCursor.getAndIncrement() == 0 ? 0 : 1;
                                    default -> defaultValue(m.getReturnType());
                                });
                    }
                    return defaultValue(method.getReturnType());
                });

        List<JdbcOutboxStore.Claim> claimed = store.claim(conn, "worker-1", 10, 30);

        long selects = executedSql.stream()
                .filter(sql -> sql.trim().toUpperCase(Locale.ROOT).startsWith("SELECT")).count();
        long updates = executedSql.stream()
                .filter(sql -> sql.trim().toUpperCase(Locale.ROOT).startsWith("UPDATE")).count();
        assertEquals(1, selects);
        assertEquals(2, updates);
        for (String sql : executedSql) {
            String upper = sql.toUpperCase(Locale.ROOT);
            assertFalse(upper.contains("FOR UPDATE"), "Must not use FOR UPDATE: " + sql);
            assertFalse(upper.contains("SKIP LOCKED"), "Must not use SKIP LOCKED: " + sql);
        }
        assertTrue(executedSql.stream().anyMatch(sql -> sql.contains("status='CLAIMED'")),
                "Update must enforce lease CAS");
        assertEquals(1, claimed.size());
        assertEquals(102L, claimed.get(0).id());
        assertTrue(claimed.get(0).claimToken().startsWith("worker-1:"));
    }

    private static OutboxEvent event(long tenantId) {
        return new OutboxEvent(1, tenantId, UUID.randomUUID().toString(),
                "Tenant", "42", 0, "tenant.provisioning.requested.v1", "1.0", "{}");
    }

    private static Connection connection(boolean autoCommit, Map<Integer, Object> parameters) {
        return connection(autoCommit, parameters, null);
    }

    private static Connection connection(boolean autoCommit, Map<Integer, Object> parameters,
            SQLException executeFailure) {
        return connection(autoCommit, parameters, executeFailure, null);
    }

    private static Connection connection(boolean autoCommit, Map<Integer, Object> parameters,
            Throwable executeFailure, Throwable rollbackFailure) {
        PreparedStatement statement = (PreparedStatement) Proxy.newProxyInstance(
                JdbcOutboxStoreTest.class.getClassLoader(), new Class<?>[]{PreparedStatement.class},
                (proxy, method, args) -> {
                    if (method.getName().startsWith("set") && args != null) {
                        parameters.put((Integer) args[0], args[1]);
                        return null;
                    }
                    if (method.getName().equals("executeUpdate")
                            || method.getName().equals("execute")) {
                        if (executeFailure != null) throw executeFailure;
                        return method.getReturnType() == boolean.class ? false : 1;
                    }
                    if (method.getName().equals("getUpdateCount")) {
                        return 1;
                    }
                    return defaultValue(method.getReturnType());
                });
        return (Connection) Proxy.newProxyInstance(
                JdbcOutboxStoreTest.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getAutoCommit")) return autoCommit;
                    if (method.getName().equals("prepareStatement")) return statement;
                    if (method.getName().equals("rollback") && rollbackFailure != null) {
                        throw rollbackFailure;
                    }
                    return defaultValue(method.getReturnType());
                });
    }

    private static InternalEventContext context(String serviceName) {
        try {
            var constructor = InternalEventContext.Provider.class.getDeclaredConstructor(String.class);
            constructor.setAccessible(true);
            return ((InternalEventContext.Provider) constructor.newInstance(serviceName)).context();
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Test provider setup failed", failure);
        }
    }

    private static int columnIndex(Object arg) {
        if (arg instanceof Integer i) return i;
        return switch (String.valueOf(arg).toLowerCase(Locale.ROOT)) {
            case "id" -> 1;
            case "tenant_id" -> 2;
            case "event_id" -> 3;
            case "event_type" -> 4;
            case "event_version" -> 5;
            case "payload_json", "payload" -> 6;
            case "retry_count" -> 7;
            default -> 0;
        };
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == byte.class) return (byte) 0;
        if (type == short.class) return (short) 0;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0F;
        if (type == double.class) return 0D;
        if (type == char.class) return '\0';
        return null;
    }
}
