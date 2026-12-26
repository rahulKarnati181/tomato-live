CREATE TABLE offers (
                        id         UUID PRIMARY KEY,
                        order_id   UUID NOT NULL REFERENCES orders(id),
                        rider_id   UUID NOT NULL REFERENCES riders(id),
                        status     TEXT NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'CANCELLED')),
                        created_at TIMESTAMPTZ NOT NULL,
                        expires_at TIMESTAMPTZ NOT NULL
);

-- the database itself refuses a second live offer for the same order
CREATE UNIQUE INDEX one_live_offer_per_order ON offers(order_id) WHERE status IN ('PENDING', 'ACCEPTED');
CREATE INDEX idx_offers_order ON offers(order_id);
CREATE INDEX idx_offers_rider_pending ON offers(rider_id) WHERE status = 'PENDING';
CREATE INDEX idx_orders_waiting ON orders(created_at) WHERE status = 'READY' AND rider_id IS NULL;