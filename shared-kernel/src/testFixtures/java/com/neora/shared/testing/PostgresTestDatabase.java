package com.neora.shared.testing;

import org.flywaydb.core.Flyway;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Each suite owns a whole disposable database, including its module schemas. */
public final class PostgresTestDatabase implements AutoCloseable {
    private final String database;
    private final long oid;
    private final JdbcTemplate admin;
    private final DriverManagerDataSource dataSource;
    private final AnnotationConfigApplicationContext context;

    public PostgresTestDatabase(String component) {
        this(component, System.getenv("BUSINESS_TEST_DB_URL"), System.getenv("BUSINESS_TEST_DB_USERNAME"),
                System.getenv("BUSINESS_TEST_DB_PASSWORD"));
    }

    public PostgresTestDatabase(String component,String targetVersion) {
        this(component,System.getenv("BUSINESS_TEST_DB_URL"),System.getenv("BUSINESS_TEST_DB_USERNAME"),System.getenv("BUSINESS_TEST_DB_PASSWORD"),targetVersion);
    }

    public PostgresTestDatabase(String component, String url, String username, String password) {
        this(component,url,username,password,null);
    }

    private PostgresTestDatabase(String component, String url, String username, String password,String targetVersion) {
        if (!component.matches("[a-z]{1,15}")) throw new IllegalArgumentException("Invalid test component");
        if ("true".equals(System.getenv("NEORA_CI"))) requireCiTarget(url, username);
        database = "ecommerce_test_" + component + "_" + UUID.randomUUID().toString().replace("-", "");
        admin = new JdbcTemplate(new DriverManagerDataSource(url, username, password));
        if ("true".equals(System.getenv("NEORA_CI"))) {
            String owner = admin.queryForObject("SELECT run_id FROM public.neora_ci_owner", String.class);
            Boolean isolatedRole = admin.queryForObject("SELECT NOT rolsuper AND rolcreatedb FROM pg_roles WHERE rolname=current_user", Boolean.class);
            if (!System.getenv("NEORA_CI_RUN").equals(owner) || !Boolean.TRUE.equals(isolatedRole)) {
                throw new IllegalStateException("CI database identity/limited role does not match this run");
            }
        }
        admin.execute("CREATE DATABASE " + database + " TEMPLATE template0");
        oid = admin.queryForObject("SELECT oid FROM pg_database WHERE datname=?", Long.class, database);
        URI source = URI.create(url.substring("jdbc:".length()));
        String target = "jdbc:postgresql://" + source.getRawAuthority() + "/" + database;
        dataSource = new DriverManagerDataSource(target, username, password);
        context = new AnnotationConfigApplicationContext();
        try {
            var migrations=Flyway.configure().dataSource(dataSource).schemas("public").defaultSchema("public")
                    .locations("classpath:db/migration");
            if(targetVersion!=null)migrations.target(targetVersion);
            migrations.load().migrate();
        } catch (RuntimeException failure) {
            try { close(); } catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
        context.registerBean(javax.sql.DataSource.class, () -> dataSource);
        context.register(Transactions.class);
    }

    public AnnotationConfigApplicationContext context() { return context; }
    public JdbcTemplate jdbc() { return new JdbcTemplate(dataSource); }
    public String url() { return dataSource.getUrl(); }

    /** Reject a live DB URL before opening any connection in CI. */
    public static void requireCiTarget(String url, String username) {
        if (url == null || !url.startsWith("jdbc:postgresql://")) throw new IllegalArgumentException("CI JDBC URL required");
        URI source = URI.create(url.substring("jdbc:".length()));
        if (!"127.0.0.1".equals(source.getHost()) || source.getPort() < 1024 ||
                source.getPort() == 5432 || source.getPort() == 5433 ||
                !"/neora_ci_control".equals(source.getPath()) || source.getUserInfo() != null ||
                source.getQuery() != null || source.getFragment() != null || !"neora_ci_test".equals(username)) {
            throw new IllegalArgumentException("CI only accepts its loopback ephemeral database and limited role");
        }
    }

    public static <T> List<T> concurrently(List<Callable<T>> actions) throws Exception {
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<T>> pending = actions.stream().map(action -> executor.submit(() -> {
                start.await();
                return action.call();
            })).toList();
            start.countDown();
            var results = new java.util.ArrayList<T>();
            for (var result : pending) results.add(result.get(30, TimeUnit.SECONDS));
            return results;
        }
    }

    @Override public void close() {
        context.close();
        if (!database.matches("ecommerce_test_[a-z]+_[a-f0-9]{32}")) throw new IllegalStateException("Unexpected test database");
        Long actual = admin.queryForObject("SELECT oid FROM pg_database WHERE datname=?", Long.class, database);
        if (actual == null || actual != oid) throw new IllegalStateException("Test database identity changed");
        admin.execute("DROP DATABASE " + database + " WITH (FORCE)");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class Transactions {
        @Bean JdbcTemplate jdbcTemplate(javax.sql.DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }
        @Bean PlatformTransactionManager transactions(javax.sql.DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }
    }
}
