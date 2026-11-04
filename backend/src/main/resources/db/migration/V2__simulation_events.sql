-- Additive ledger; never reuse the analyst's one-to-one SimulationLog.
alter table CampaignResult add column eventSequence bigint not null default 0;
alter table CampaignResult add column closureReason varchar(255);
alter table CampaignResult add constraint uq_result_id_org unique (id, organization_id);
create table SimulationEvent (
    id bigint not null auto_increment,
    simulation_id bigint not null,
    organization_id bigint not null,
    sequenceNumber bigint not null,
    registeredAt datetime(6) not null,
    type enum ('OPENED','REPLIED','CLICKED','REPORTED','DATA_SUBMITTED') not null,
    disposition enum ('ACCEPTED','LATE','IGNORED') not null,
    reason enum ('OBSERVATION','FIRST_ACTION','TERMINAL_OUTCOME','DUPLICATE','DELIVERY_NOT_CONFIRMED','CANCELLED','CAMPAIGN_NOT_RUNNING','BEFORE_START','EXPIRED') not null,
    source varchar(64) /*! COLLATE utf8mb4_bin */,
    deduplicationKey varchar(255) /*! COLLATE utf8mb4_bin */,
    primary key (id),
    constraint uq_event_sequence unique (simulation_id, sequenceNumber),
    constraint fk_event_result_org foreign key (simulation_id, organization_id) references CampaignResult (id, organization_id),
    constraint ck_event_sequence check (sequenceNumber > 0),
    constraint ck_event_key_source check (deduplicationKey is null or source is not null)
) engine=InnoDB;
create index ix_event_dedup on SimulationEvent (simulation_id, type, source, deduplicationKey);
