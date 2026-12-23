INSERT INTO players (player_id, balance) VALUES
    ('deepu1', 150.50),
    ('P-10001', 99.00),
    ('default', 0.00)
ON CONFLICT (player_id) DO NOTHING;