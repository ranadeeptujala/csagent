package com.csagent.balance;

import java.util.Optional;

public interface PlayerBalanceStore {

    Optional<PlayerBalance> findByPlayerId(String playerId);

    String sourceName();
}