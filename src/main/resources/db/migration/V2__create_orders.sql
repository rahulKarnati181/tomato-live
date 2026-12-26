CREATE TABLE orders (
                        id              UUID PRIMARY KEY,
                        customer_id     UUID NOT NULL REFERENCES users(id),
                        restaurant_id   UUID NOT NULL REFERENCES restaurants(id),
                        rider_id        UUID REFERENCES riders(id),
                        status          TEXT NOT NULL CHECK (status IN
                                                             ('PLACED','ACCEPTED','READY','PICKED_UP','DELIVERED','CANCELLED')),
                        paid            BOOLEAN NOT NULL DEFAULT FALSE,
                        total           NUMERIC(10,2) NOT NULL CHECK (total >= 0),
                        drop_lat        DOUBLE PRECISION NOT NULL,
                        drop_lng        DOUBLE PRECISION NOT NULL,
                        idempotency_key TEXT NOT NULL,
                        created_at      TIMESTAMPTZ NOT NULL,
                        UNIQUE (customer_id, idempotency_key)
);

CREATE TABLE order_items (
                             id       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                             order_id UUID NOT NULL REFERENCES orders(id),
                             name     TEXT NOT NULL,
                             quantity INT NOT NULL CHECK (quantity > 0),
                             price    NUMERIC(10,2) NOT NULL CHECK (price >= 0)
);
CREATE INDEX idx_order_items_order ON order_items(order_id);

CREATE TABLE order_status_history (
                                      id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                                      order_id   UUID NOT NULL REFERENCES orders(id),
                                      status     TEXT NOT NULL,
                                      changed_by UUID,
                                      changed_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_history_order ON order_status_history(order_id);

CREATE TABLE payment_events (
                                id          TEXT PRIMARY KEY,
                                order_id    UUID NOT NULL REFERENCES orders(id),
                                amount      NUMERIC(10,2) NOT NULL,
                                received_at TIMESTAMPTZ NOT NULL
);