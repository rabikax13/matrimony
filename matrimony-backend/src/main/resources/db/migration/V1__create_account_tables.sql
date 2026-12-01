
-- V1: Create account tables

CREATE TABLE accounts (
                          id UUID PRIMARY KEY,
                          role VARCHAR(20) NOT NULL,
                          status VARCHAR(20) NOT NULL,
                          created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE account_private (
                                 account_id UUID PRIMARY KEY REFERENCES accounts(id),
                                 email_encrypted TEXT NOT NULL,
                                 email_hash VARCHAR(64) NOT NULL UNIQUE,
                                 password_hash TEXT NOT NULL
);
