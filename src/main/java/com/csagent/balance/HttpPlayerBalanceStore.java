package com.csagent.balance;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Component
@ConditionalOnProperty(name = "app.balance.store", havingValue = "http")
public class HttpPlayerBalanceStore implements PlayerBalanceStore {

    private static final Logger log = LoggerFactory.getLogger(HttpPlayerBalanceStore.class);

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public HttpPlayerBalanceStore(
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper,
            @Value("${app.dummy.player-service.base-url:http://127.0.0.1:8080}") String baseUrl) {
        this.objectMapper = objectMapper;
        this.restClient = restClientBuilder.baseUrl(baseUrl.strip().replaceAll("/$", "")).build();
    }

    @Override
    public Optional<PlayerBalance> findByPlayerId(String playerId) {
        try {
            String body = restClient.get()
                    .uri(uri -> uri.path("/api/dummy/player/balance").queryParam("playerId", playerId).build())
                    .retrieve()
                    .body(String.class);
            if (body == null || body.isBlank()) {
                return Optional.empty();
            }
            JsonNode node = objectMapper.readTree(body);
            return Optional.of(new PlayerBalance(
                    node.path("playerId").asText(playerId),
                    node.path("balance").decimalValue(),
                    node.path("currency").asText("USD"),
                    node.path("source").asText(sourceName())));
        }
        catch (Exception ex) {
            log.warn("HTTP player balance lookup failed playerId={}: {}", playerId, ex.toString());
            return Optional.empty();
        }
    }

    @Override
    public String sourceName() {
        return "dummy-player-service";
    }
}