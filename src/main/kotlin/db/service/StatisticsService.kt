package db.service

import db.Database
import db.model.CategoryStatistic
import db.model.PersonStatistic
import db.translateSql
import java.util.UUID

class StatisticsService internal constructor(
    private val database: Database,
) {
    fun byCategory(): List<CategoryStatistic> =
        translateSql {
            database.read { connection ->
                connection.prepareStatement("CALL sp_get_statistics_by_category()").use { statement ->
                    statement.executeQuery().use { resultSet ->
                        buildList {
                            while (resultSet.next()) {
                                add(
                                    CategoryStatistic(
                                        category = resultSet.getString("category"),
                                        count = resultSet.getInt("item_count"),
                                        totalPrice = resultSet.getBigDecimal("total_price"),
                                        usersCount = resultSet.getInt("users_count"),
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }

    fun byPerson(): List<PersonStatistic> =
        translateSql {
            database.read { connection ->
                connection.prepareStatement("CALL sp_get_statistics_by_person()").use { statement ->
                    statement.executeQuery().use { resultSet ->
                        buildList {
                            while (resultSet.next()) {
                                add(
                                    PersonStatistic(
                                        responsiblePerson =
                                            UUID.fromString(
                                                resultSet.getString("responsible_person"),
                                            ),
                                        responsiblePersonName = resultSet.getString("responsible_person_name"),
                                        count = resultSet.getInt("item_count"),
                                        totalPrice = resultSet.getBigDecimal("total_price"),
                                        usersCount = resultSet.getInt("users_count"),
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
}
