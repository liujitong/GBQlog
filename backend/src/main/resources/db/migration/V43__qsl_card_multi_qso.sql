CREATE TABLE qsl_card_qso (
    card_id BIGINT NOT NULL,
    qso_id BIGINT NOT NULL,
    PRIMARY KEY (card_id, qso_id)
);

CREATE INDEX idx_qsl_card_qso_qso ON qsl_card_qso (qso_id);

INSERT INTO qsl_card_qso (card_id, qso_id)
SELECT id, qso_id FROM qsl_card WHERE qso_id IS NOT NULL;
