/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.physical;

import com.scalar.db.analytics.api.model.DataSource;
import com.scalar.db.analytics.api.model.datasource.provider.rdbms.MySql;
import com.scalar.db.analytics.api.model.datasource.provider.rdbms.PostgreSql;
import java.util.LinkedHashMap;

/**
 * Reads the data sources that released versions registered in the upstream catalog as registrations
 * of their Connectors.
 *
 * <p>Released versions registered only PostgreSQL and MySQL sources there, with fixed connection
 * settings. Each maps to the options its Connector was opened with when those versions read it.
 */
final class LegacyRegistrations {
  private LegacyRegistrations() {}

  static DataSourceConnection connection(DataSource dataSource) {
    var options = new LinkedHashMap<String, DataSourceConnection.OptionValue>();
    return switch (dataSource.getProvider()) {
      case PostgreSql postgreSql -> {
        options.put("host", plain(postgreSql.getHost()));
        options.put("port", plain(Integer.toString(postgreSql.getPort())));
        options.put("database", plain(postgreSql.getDatabase()));
        options.put("user", plain(postgreSql.getUsername()));
        options.put("password", hidden(postgreSql.getPassword()));
        yield new DataSourceConnection("postgresql", options);
      }
      // The MySQL Connector reads the whole server and takes no database, so a registered database
      // is not carried. MySQL declares BOOL and BOOLEAN as tinyint(1), which the released versions
      // read as BOOLEAN.
      case MySql mySql -> {
        options.put("host", plain(mySql.getHost()));
        options.put("port", plain(Integer.toString(mySql.getPort())));
        options.put("user", plain(mySql.getUsername()));
        options.put("password", hidden(mySql.getPassword()));
        options.put("tinyint1_as_boolean", plain("true"));
        yield new DataSourceConnection("mysql", options);
      }
      default ->
          throw new PhysicalCatalogException(
              new PhysicalCatalogError.OperationFailed(
                  "The Physical Catalog returned an unsupported data source."));
    };
  }

  private static DataSourceConnection.OptionValue plain(String value) {
    return new DataSourceConnection.OptionValue.Plain(value);
  }

  private static DataSourceConnection.OptionValue hidden(String value) {
    return new DataSourceConnection.OptionValue.Hidden(Secret.of(value));
  }
}
