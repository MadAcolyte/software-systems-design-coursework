ALTER TABLE OutboundJob ADD COLUMN confirmed_failure BOOLEAN NOT NULL DEFAULT FALSE;
CREATE TABLE WorkRetry (
 id VARCHAR(36) PRIMARY KEY,
 organization_id BIGINT NOT NULL,
 simulation_id BIGINT NOT NULL,
 actor_id BIGINT NOT NULL,
 requested_at DATETIME(6) NOT NULL,
 work_kind VARCHAR(16) NOT NULL,
 reference_id VARCHAR(36) NOT NULL,
 reason VARCHAR(500) NOT NULL,
 result VARCHAR(32) NOT NULL,
 FOREIGN KEY (simulation_id, organization_id) REFERENCES CampaignResult(id, organization_id)
);
CREATE TABLE WorkReconciliation (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 outbound_id VARCHAR(36) NOT NULL,
 attempted_at DATETIME(6) NOT NULL,
 status VARCHAR(32) NOT NULL,
 FOREIGN KEY (outbound_id) REFERENCES OutboundJob(id)
);
