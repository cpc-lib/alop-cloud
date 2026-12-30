package cc.ivera.alop.framework.mybatis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class AlopTransactionFactoryTest {

  interface TestTxMapper {
    @Insert("INSERT INTO kv_store (id, val) VALUES (#{id}, #{val})")
    int insertKv(@Param("id") long id, @Param("val") String val);

    @Select("SELECT version FROM cas_guard WHERE id = #{id}")
    long readGuardVersion(@Param("id") long id);

    @Update("UPDATE cas_guard SET version = version + 1 WHERE id = #{id} AND version = #{expectedVersion}")
    int bumpGuardCas(@Param("id") long id, @Param("expectedVersion") long expectedVersion);

    @Select("SELECT COUNT(*) FROM slot_occ WHERE guard_id = #{guardId}")
    int countOccupancies(@Param("guardId") long guardId);

    @Insert("INSERT INTO slot_occ (id, guard_id) VALUES (#{id}, #{guardId})")
    int insertOccupancy(@Param("id") long id, @Param("guardId") long guardId);
  }

  private static JdbcDataSource newH2() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL(
        "jdbc:h2:mem:txfactory_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE kv_store (id BIGINT PRIMARY KEY, val VARCHAR(64) NOT NULL)");
      st.execute("CREATE TABLE cas_guard (id BIGINT PRIMARY KEY, version BIGINT NOT NULL)");
      st.execute("CREATE TABLE slot_occ (id BIGINT PRIMARY KEY, guard_id BIGINT NOT NULL)");
      st.execute("INSERT INTO cas_guard (id, version) VALUES (9006, 0)");
    }
    return ds;
  }

  private static SqlSessionFactory newFactory(JdbcDataSource ds) throws Exception {
    AlopMybatisPlusAutoConfiguration cfg = new AlopMybatisPlusAutoConfiguration();
    MybatisSqlSessionFactoryBean bean = new MybatisSqlSessionFactoryBean();
    bean.setDataSource(ds);
    cfg.alopTransactionFactoryCustomizer().customize(bean);
    SqlSessionFactory factory = bean.getObject();
    factory.getConfiguration().addMapper(TestTxMapper.class);
    return factory;
  }

  @Test
  void openSessionFalseEnforcesRealJdbcTransactionForMapperAndRawJdbc() throws Exception {
    JdbcDataSource ds = newH2();
    SqlSessionFactory factory = newFactory(ds);

    assertInstanceOf(
        AlopTransactionFactory.class,
        factory.getConfiguration().getEnvironment().getTransactionFactory());

    // 1. Mapper write + session.rollback() rolls back cleanly
    try (SqlSession session = factory.openSession(false)) {
      assertFalse(session.getConnection().getAutoCommit(), "openSession(false) must run with autoCommit=false");
      session.getMapper(TestTxMapper.class).insertKv(1L, "mapper-rolled-back");
      session.rollback();
    }
    assertEquals(0, countRows(ds, 1L), "Mapper rolled-back row must not be persisted");

    // 2. Mapper write + session.commit() persists atomically
    try (SqlSession session = factory.openSession(false)) {
      assertFalse(session.getConnection().getAutoCommit());
      session.getMapper(TestTxMapper.class).insertKv(2L, "mapper-committed");
      session.commit();
    }
    assertEquals(1, countRows(ds, 2L), "Mapper committed row must be persisted");

    // 3. Raw JDBC write + uncommitted close rolls back safely (never implicitly commits on resetAutoCommit)
    try (SqlSession session = factory.openSession(false)) {
      Connection c = session.getConnection();
      assertFalse(c.getAutoCommit());
      try (PreparedStatement ps = c.prepareStatement("INSERT INTO kv_store (id, val) VALUES (3, 'raw-uncommitted')")) {
        ps.executeUpdate();
      }
      session.rollback();
    }
    assertEquals(0, countRows(ds, 3L), "Raw JDBC uncommitted row must be rolled back on close");

    // 4. Raw JDBC write + session.commit(true) persists cleanly
    try (SqlSession session = factory.openSession(false)) {
      Connection c = session.getConnection();
      try (PreparedStatement ps = c.prepareStatement("INSERT INTO kv_store (id, val) VALUES (4, 'raw-committed')")) {
        ps.executeUpdate();
      }
      session.commit(true);
    }
    assertEquals(1, countRows(ds, 4L), "Raw JDBC force-committed row must be persisted");

    // 5. openSession(true) keeps autocommit mode
    try (SqlSession session = factory.openSession(true)) {
      assertTrue(session.getConnection().getAutoCommit());
    }

    // 6. Caller-owned Connection works cleanly
    try (Connection externalConn = ds.getConnection()) {
      externalConn.setAutoCommit(false);
      SqlSession session = factory.openSession(externalConn);
      assertFalse(session.getConnection().getAutoCommit());
      externalConn.rollback();
      externalConn.setAutoCommit(true);
    }
  }

  @Test
  void concurrentLockFreeCasGuardPreventsDoubleBookingUnderTwelveThreads() throws Exception {
    JdbcDataSource ds = newH2();
    SqlSessionFactory factory = newFactory(ds);

    int workers = 12;
    CountDownLatch ready = new CountDownLatch(workers);
    CountDownLatch go = new CountDownLatch(1);
    AtomicInteger winners = new AtomicInteger();
    AtomicInteger conflicts = new AtomicInteger();
    ExecutorService pool = Executors.newFixedThreadPool(workers);

    try {
      List<Future<?>> futs = new ArrayList<>();
      for (int i = 0; i < workers; i++) {
        final long occId = 1000L + i;
        futs.add(pool.submit(() -> {
          ready.countDown();
          try {
            go.await();
          } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return;
          }
          long expectedVer;
          try (SqlSession readSession = factory.openSession(true)) {
            expectedVer = readSession.getMapper(TestTxMapper.class).readGuardVersion(9006L);
          }
          try (SqlSession session = factory.openSession(false)) {
            TestTxMapper mapper = session.getMapper(TestTxMapper.class);
            if (mapper.bumpGuardCas(9006L, expectedVer) != 1) {
              session.rollback();
              conflicts.incrementAndGet();
              return;
            }
            if (mapper.countOccupancies(9006L) > 0) {
              session.rollback();
              conflicts.incrementAndGet();
              return;
            }
            mapper.insertOccupancy(occId, 9006L);
            session.commit();
            winners.incrementAndGet();
          }
        }));
      }
      ready.await();
      go.countDown();
      for (Future<?> f : futs) {
        f.get();
      }
    } finally {
      pool.shutdownNow();
    }

    assertEquals(1, winners.get(), "Exactly 1 worker must win the lock-free CAS reservation");
    assertEquals(workers - 1, conflicts.get(), "All other 11 workers must observe a clean CAS conflict");
    try (SqlSession check = factory.openSession(true)) {
      assertEquals(1, check.getMapper(TestTxMapper.class).countOccupancies(9006L), "Zero double-bookings allowed");
    }
  }

  private static int countRows(JdbcDataSource ds, long id) throws Exception {
    try (Connection c = ds.getConnection();
         PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM kv_store WHERE id = ?")) {
      ps.setLong(1, id);
      try (ResultSet rs = ps.executeQuery()) {
        rs.next();
        return rs.getInt(1);
      }
    }
  }
}
