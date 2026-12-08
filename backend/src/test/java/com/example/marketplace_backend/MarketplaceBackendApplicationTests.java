package com.example.marketplace_backend;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** This class boots the real default datasource (development MySQL); only run it against MySQL. */
@EnabledIfEnvironmentVariable(named = "TEST_DB_DRIVER", matches = "com.mysql.cj.jdbc.Driver")
@SpringBootTest
class MarketplaceBackendApplicationTests {

	@Autowired
	private DataSource dataSource;

	@Test
	void contextLoads() {
	}

	@Test
	void databaseConnectionWorks() throws Exception {
		try (Connection connection = dataSource.getConnection();
				Statement statement = connection.createStatement();
				ResultSet result = statement.executeQuery("SELECT 1, DATABASE()")) {
			assertTrue(result.next());
			assertEquals(1, result.getInt(1));
			assertEquals(connection.getCatalog(), result.getString(2));
			assertTrue(result.getString(2) != null && !result.getString(2).isBlank());
		}
	}

}
