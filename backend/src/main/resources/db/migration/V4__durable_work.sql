-- No possible send is automatically retried. Quarantine has no tenant attribution.
alter table Conversation add constraint uq_conversation_simulation unique (simulation_id);
create table MailboxSyncState (
    mailbox_id varchar(128) /*! COLLATE utf8mb4_bin */ not null primary key,
    cursor_value varchar(512), version bigint not null default 0,
    updated_at datetime(6) not null
) engine=InnoDB;
create table InboundWork (
    id varchar(36) not null primary key,
    mailbox_id varchar(128) /*! COLLATE utf8mb4_bin */ not null,
    gmail_id varchar(128) /*! COLLATE utf8mb4_bin */ not null,
    thread_id varchar(128), message_id varchar(512), reference_ids longtext,
    sender_address varchar(320) not null, subject longtext, content longtext not null,
    received_at datetime(6) not null,
    organization_id bigint, simulation_id bigint,
    stage varchar(32) not null default 'QUARANTINED',
    chat_message_id bigint, claim_token varchar(36), lease_until datetime(6),
    attempts integer not null default 0, last_error longtext, updated_at datetime(6) not null,
    constraint uq_inbound_provider unique (mailbox_id, gmail_id),
    constraint uq_inbound_scope unique (id, simulation_id, organization_id),
    constraint uq_inbound_chat unique (chat_message_id),
    constraint fk_inbound_scope foreign key (simulation_id, organization_id) references CampaignResult(id, organization_id),
    constraint fk_inbound_chat foreign key (chat_message_id) references ChatMessage(id),
    constraint ck_inbound_scope check ((organization_id is null and simulation_id is null and stage = 'QUARANTINED')
        or (organization_id is not null and simulation_id is not null and stage in ('ACCEPTED','INPUT_COMMITTED','VALIDATED')))
) engine=InnoDB;
create table OutboundJob (
    id varchar(36) not null primary key,
    organization_id bigint not null, simulation_id bigint not null,
    inbound_id varchar(36), initial_simulation_id bigint,
    recipient varchar(320) not null, scenario longtext, persona longtext,
    subject_snapshot longtext not null, body_snapshot longtext not null,
    rendered_subject longtext, rendered_body longtext,
    message_id varchar(255) /*! COLLATE utf8mb4_bin */ not null, reference_ids longtext,
    mailbox_id varchar(128), gmail_id varchar(128), thread_id varchar(128),
    state varchar(16) not null default 'PENDING', attempts integer not null default 0,
    claim_token varchar(36), lease_until datetime(6), last_error longtext,
    created_at datetime(6) not null, updated_at datetime(6) not null,
    validated_at datetime(6), sending_at datetime(6), sent_at datetime(6),
    constraint uq_initial_job unique (initial_simulation_id),
    constraint uq_reply_job unique (inbound_id),
    constraint uq_outbound_message unique (message_id),
    constraint uq_outbound_scope unique (id, simulation_id, organization_id),
    constraint fk_outbound_scope foreign key (simulation_id, organization_id) references CampaignResult(id, organization_id),
    constraint fk_reply_input foreign key (inbound_id, simulation_id, organization_id) references InboundWork(id, simulation_id, organization_id),
    constraint ck_outbound_kind check ((inbound_id is null and initial_simulation_id is not null and initial_simulation_id = simulation_id)
        or (inbound_id is not null and initial_simulation_id is null)),
    constraint ck_outbound_state check (state in ('PENDING','SENDING','SENT','FAILED','UNCERTAIN')),
    constraint ck_outbound_sent check ((state = 'SENT' and sent_at is not null) or (state <> 'SENT' and sent_at is null))
) engine=InnoDB;
-- One identity namespace for BOTH directions prevents ambiguous mailbox correlation.
create table ProviderMessageIdentity (
    mailbox_id varchar(128) /*! COLLATE utf8mb4_bin */ not null,
    gmail_id varchar(128) /*! COLLATE utf8mb4_bin */ not null,
    inbound_id varchar(36), outbound_id varchar(36),
    primary key (mailbox_id, gmail_id),
    constraint fk_identity_inbound foreign key (inbound_id) references InboundWork(id),
    constraint fk_identity_outbound foreign key (outbound_id) references OutboundJob(id),
    constraint ck_identity_direction check ((inbound_id is null and outbound_id is not null)
        or (inbound_id is not null and outbound_id is null))
) engine=InnoDB;
create table AiAttempt (
    id varchar(36) not null primary key, inbound_id varchar(36) not null,
    organization_id bigint not null, simulation_id bigint not null,
    attempt_number integer not null, claim_token varchar(36) not null,
    started_at datetime(6) not null, completed_at datetime(6),
    candidate longtext, review longtext, approved bit, last_error longtext,
    constraint uq_ai_attempt unique (inbound_id, attempt_number),
    constraint fk_ai_input foreign key (inbound_id, simulation_id, organization_id) references InboundWork(id, simulation_id, organization_id)
) engine=InnoDB;
create index ix_outbound_pending on OutboundJob(state, lease_until);
create index ix_inbound_pending on InboundWork(stage, lease_until);
