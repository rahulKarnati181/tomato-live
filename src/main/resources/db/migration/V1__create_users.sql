CREATE TABLE users (
                       id            UUID PRIMARY KEY,
                       name          TEXT NOT NULL,
                       email         TEXT UNIQUE,
                       password_hash TEXT,
                       role          TEXT NOT NULL CHECK (role IN ('CUSTOMER', 'RESTAURANT', 'RIDER', 'ADMIN')),
                       created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE restaurants (
                             id  UUID PRIMARY KEY REFERENCES users(id),
                             lat DOUBLE PRECISION NOT NULL,
                             lng DOUBLE PRECISION NOT NULL
);

CREATE TABLE riders (
                        id            UUID PRIMARY KEY REFERENCES users(id),
                        capacity      INT NOT NULL DEFAULT 2 CHECK (capacity > 0),
                        active_orders INT NOT NULL DEFAULT 0,
                        CHECK (active_orders >= 0 AND active_orders <= capacity)
);