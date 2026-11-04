alter table InboundWork add column email_date datetime(6);
alter table InboundWork add column registered_at datetime(6);
alter table InboundWork add column participant_address varchar(320);
alter table InboundWork add column processing_disposition varchar(32);
-- The input itself is the durable task16 intent. Sequence comes from the task7 ledger.
alter table InboundWork add column input_sequence bigint;
-- Stable insertion order also distinguishes messages received in the same poll/clock tick.
alter table InboundWork add column ingest_sequence bigint not null auto_increment unique;
alter table InboundWork add constraint uq_input_sequence unique (simulation_id, input_sequence);
alter table InboundWork add constraint ck_reply_processing check (processing_disposition is null or
    processing_disposition in ('ELIGIBLE','PAUSED','EXPIRED','CANCELLED','TERMINAL','UNSENT','INACTIVE'));
create index ix_reply_order on InboundWork(organization_id, simulation_id, input_sequence);
