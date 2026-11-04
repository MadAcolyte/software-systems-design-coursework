alter table AiAttempt add column normalized_candidate longtext;
alter table AiAttempt add column disposition varchar(32);
alter table AiAttempt add column model varchar(255);
alter table AiAttempt add column generation_finished_at datetime(6);
alter table AiAttempt add column review_started_at datetime(6);
alter table AiAttempt add column failure_kind varchar(32);
alter table AiAttempt add column recoverable boolean not null default false;
alter table AiAttempt add column scenario_relevant boolean;
alter table AiAttempt add column persona_consistent boolean;
alter table AiAttempt add column within_boundaries boolean;
alter table InboundWork add column ai_status varchar(32) not null default 'READY';
alter table InboundWork add constraint ck_ai_status check (ai_status in ('READY','RUNNING','FAILED','PREPARED','SUPPRESSED'));
-- Existing failed/claimed work must not become a fresh automatic generation on upgrade.
update InboundWork set ai_status='PREPARED' where stage='VALIDATED';
update InboundWork set ai_status='FAILED' where stage='INPUT_COMMITTED' and attempts>0 and claim_token is null;
update InboundWork set ai_status='RUNNING' where claim_token is not null;
create table WorkTechnicalEvent (
    organization_id bigint not null, simulation_id bigint not null,
    sequence_number bigint not null, registered_at datetime(6) not null,
    state varchar(32) not null, reference_id varchar(36) not null, reason varchar(512),
    primary key (simulation_id, sequence_number),
    constraint fk_work_event_scope foreign key (simulation_id, organization_id) references CampaignResult(id, organization_id)
) engine=InnoDB;
