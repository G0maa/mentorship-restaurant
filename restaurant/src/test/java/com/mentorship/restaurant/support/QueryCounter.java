package com.mentorship.restaurant.support;

import jakarta.persistence.EntityManagerFactory;
import lombok.RequiredArgsConstructor;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class QueryCounter {

  private final EntityManagerFactory entityManagerFactory;

  public long statementsDuring(Runnable request) {
    Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    if (!statistics.isStatisticsEnabled()) {
      throw new IllegalStateException(
          "Hibernate statistics are off: the test needs the 'test' profile");
    }
    statistics.clear();
    request.run();
    return statistics.getPrepareStatementCount();
  }
}
