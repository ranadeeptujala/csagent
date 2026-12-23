CREATE KEYSPACE IF NOT EXISTS cs_rag
  WITH replication = {'class': 'SimpleStrategy', 'replication_factor': 1};