package edu.cvmatch.db;

import edu.cvmatch.config.CvMatchProperties;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Applies db/schema.sql on every start, before the server accepts requests.
 * The script is idempotent (IF NOT EXISTS); it runs in one transaction under a
 * transaction-scoped advisory lock, so the backend and a parallel
 * {@code docker compose run backend seed} never race on DDL. Unlike
 * docker-entrypoint-initdb.d this also works on an existing volume.
 */
@Component
class SchemaInitializer implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(SchemaInitializer.class);
    private static final String SCRIPT = "db/schema.sql";

    private final DataSource dataSource;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final boolean enabled;

    SchemaInitializer(DataSource dataSource, JdbcClient jdbc, PlatformTransactionManager transactionManager,
                      CvMatchProperties properties) {
        this.dataSource = dataSource;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.enabled = properties.schema().apply();
    }

    @Override
    public void afterPropertiesSet() {
        if (!enabled) {
            return;
        }
        transaction.executeWithoutResult(status -> {
            jdbc.sql("SELECT pg_advisory_xact_lock(hashtext('cv-match:schema'))").query().singleRow();
            ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(dataSource), new ClassPathResource(SCRIPT));
        });
        log.info("schema {} applied", SCRIPT);
    }
}
