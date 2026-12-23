package com.csagent.balance;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import com.zaxxer.hikari.HikariDataSource;

@Configuration
@ConditionalOnExpression(
        "'${app.balance.store:postgres}' == 'postgres' || '${app.agent.checkpoint.store:postgres}' == 'postgres'")
@EnableConfigurationProperties(PlayerBalancePostgresProperties.class)
public class PlayerBalanceDataSourceConfig {

    @Bean(name = "playerBalanceDataSource", destroyMethod = "close")
    DataSource playerBalanceDataSource(PlayerBalancePostgresProperties props) {
        HikariDataSource ds = new HikariDataSource();
        ds.setJdbcUrl(props.url());
        ds.setUsername(props.username());
        ds.setPassword(props.password());
        ds.setMaximumPoolSize(4);
        ds.setPoolName("player-balance-pool");
        return ds;
    }

    @Bean(name = "playerBalanceJdbc")
    JdbcTemplate playerBalanceJdbc(@Qualifier("playerBalanceDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean
    PlayerBalanceSchemaInitializer playerBalanceSchemaInitializer(
            @Qualifier("playerBalanceDataSource") DataSource dataSource) {
        return new PlayerBalanceSchemaInitializer(dataSource);
    }

    static final class PlayerBalanceSchemaInitializer {
        PlayerBalanceSchemaInitializer(DataSource dataSource) {
            var populator = new ResourceDatabasePopulator();
            populator.addScript(new ClassPathResource("db/player-balance-schema.sql"));
            populator.addScript(new ClassPathResource("db/player-balance-seed.sql"));
            populator.addScript(new ClassPathResource("db/agent-thread-schema.sql"));
            populator.execute(dataSource);
        }
    }
}