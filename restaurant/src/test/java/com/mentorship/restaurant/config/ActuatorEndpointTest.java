package com.mentorship.restaurant.config;

import com.mentorship.restaurant.support.JwtTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.RestTestClient;

/** Tests run with the local profile active, so they see its actuator exposure. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ActuatorEndpointTest {

  @Autowired private RestTestClient client;
  @Autowired private JwtTestSupport jwts;

  @Test
  void healthIsPublic() {
    client
        .get()
        .uri("/actuator/health")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.status")
        .isEqualTo("UP")
        .jsonPath("$.components")
        .doesNotExist();
  }

  @Test
  void metricsNeedsAToken() {
    client.get().uri("/actuator/metrics").exchange().expectStatus().isUnauthorized();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/actuator/metrics", "/actuator/loggers", "/actuator/httpexchanges"})
  void localEndpointsAnswerWithAToken(String path) {
    withToken(path).expectStatus().isOk();
  }

  @ParameterizedTest
  @ValueSource(strings = {"/actuator/env", "/actuator/heapdump", "/actuator/configprops"})
  void sensitiveEndpointsAreNotExposed(String path) {
    withToken(path).expectStatus().isNotFound();
  }

  private RestTestClient.ResponseSpec withToken(String path) {
    return client
        .get()
        .uri(path)
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwts.tokenFor(JwtTestSupport.ADMIN))
        .exchange();
  }
}
