-- Only verified reporter + confirmed outgoing identity can acquire tenant scope.
create table ReportDecision (
    inbound_id varchar(36) not null primary key,
    organization_id bigint, simulation_id bigint,
    reporter varchar(320), embedded_message_id varchar(512), outbound_id varchar(36),
    reason varchar(64) not null, registered_at datetime(6) not null,
    event_id bigint,
    constraint fk_report_inbound foreign key (inbound_id) references InboundWork(id),
    constraint fk_report_scope foreign key (simulation_id, organization_id) references CampaignResult(id, organization_id),
    constraint fk_report_outbound foreign key (outbound_id) references OutboundJob(id),
    constraint fk_report_event foreign key (event_id) references SimulationEvent(id),
    constraint ck_report_scope check ((organization_id is null and simulation_id is null and event_id is null)
        or (organization_id is not null and simulation_id is not null and outbound_id is not null))
) engine=InnoDB;
