-- =====================================================================
-- Phishing simulation platform: database creation script with mock data
-- =====================================================================
-- Target: MySQL 8.x. Creates (or recreates) every table the backend uses
-- and fills it with demo data: an organisation with one user of each role,
-- several employees, phishing templates of every difficulty, and trainings.
-- A second organisation shows that data is kept apart per organisation.
--
-- WARNING: drops and recreates all application tables, so existing data in
-- phishing_simulation is lost.
--
-- Sign-in credentials are listed in database/README.md.
--
-- The schema matches what Hibernate generates (spring.jpa.hibernate.ddl-auto
-- = update), so the backend starts on this database without changing it.
-- Passwords are stored as PBKDF2-HMAC-SHA256 hashes (600 000 iterations), the
-- same format the backend's PasswordHasher writes.
-- =====================================================================

CREATE DATABASE IF NOT EXISTS phishing_simulation
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE phishing_simulation;

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

DROP TABLE IF EXISTS conversation_turns, conversation_turns_SEQ,
  reply_conversations, reply_conversations_SEQ,
  campaign_results, campaign_results_SEQ, campaign_targets,
  campaigns, campaigns_SEQ,
  training_ratings, training_ratings_SEQ,
  training_assignments, training_assignments_SEQ,
  trainings, trainings_SEQ,
  phishing_templates, phishing_templates_seq,
  gmail_connections, gmail_connections_SEQ,
  gmail_pending_authorizations, gmail_pending_authorizations_SEQ,
  organization_ai_settings,
  user_sessions, user_sessions_SEQ,
  users, users_seq,
  organizations;

SET FOREIGN_KEY_CHECKS = 1;

-- ---------------------------------------------------------------------
-- Schema
-- ---------------------------------------------------------------------

CREATE TABLE organizations (
  id bigint NOT NULL,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE users (
  id bigint NOT NULL,
  createdAt datetime(6) DEFAULT NULL,
  deactivatedAt datetime(6) DEFAULT NULL,
  email varchar(255) DEFAULT NULL,
  lastLoginAt datetime(6) DEFAULT NULL,
  name varchar(255) DEFAULT NULL,
  passwordHash varchar(255) DEFAULT NULL,
  role enum('CYBERSECURITY_ANALYST','CYBERSECURITY_ENGINEER','CYBERSECURITY_MANAGER','EMPLOYEE') DEFAULT NULL,
  surname varchar(255) DEFAULT NULL,
  organization_id bigint DEFAULT NULL,
  PRIMARY KEY (id),
  KEY FKqpugllwvyv37klq7ft9m8aqxk (organization_id),
  CONSTRAINT FKqpugllwvyv37klq7ft9m8aqxk FOREIGN KEY (organization_id) REFERENCES organizations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE users_seq (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_sessions (
  id bigint NOT NULL,
  expiresAt datetime(6) NOT NULL,
  tokenHash varchar(64) NOT NULL,
  userId bigint NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY UK49rcbfq120y75db0c4l9es45k (tokenHash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_sessions_SEQ (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE phishing_templates (
  id bigint NOT NULL,
  archivedAt datetime(6) DEFAULT NULL,
  bodyHtml longtext,
  createdAt datetime(6) DEFAULT NULL,
  description varchar(255) DEFAULT NULL,
  difficulty enum('EASY','HARD','MEDIUM') DEFAULT NULL,
  landingPageUrl varchar(255) DEFAULT NULL,
  name varchar(255) DEFAULT NULL,
  subject varchar(255) DEFAULT NULL,
  updatedAt datetime(6) DEFAULT NULL,
  created_by_id bigint DEFAULT NULL,
  PRIMARY KEY (id),
  KEY FKd2eg159hon0piydsekuj86n39 (created_by_id),
  CONSTRAINT FKd2eg159hon0piydsekuj86n39 FOREIGN KEY (created_by_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE phishing_templates_seq (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE campaigns (
  id bigint NOT NULL,
  completedAt datetime(6) DEFAULT NULL,
  createdAt datetime(6) DEFAULT NULL,
  name varchar(255) DEFAULT NULL,
  status enum('ACTIVE','COMPLETED','DRAFT','PAUSED') DEFAULT NULL,
  analyst_id bigint NOT NULL,
  created_by_id bigint NOT NULL,
  organization_id bigint NOT NULL,
  template_id bigint NOT NULL,
  PRIMARY KEY (id),
  KEY FK8k97mdvyxd2sxb71rkrwtd84t (analyst_id),
  KEY FKnqseor52lfjjx0tnrfhei9syh (created_by_id),
  KEY FKsatdia4ouyp8u32ivbg3k3q11 (organization_id),
  KEY FKg6ccppmnp7ojbjd5v0ebj25ia (template_id),
  CONSTRAINT FK8k97mdvyxd2sxb71rkrwtd84t FOREIGN KEY (analyst_id) REFERENCES users (id),
  CONSTRAINT FKg6ccppmnp7ojbjd5v0ebj25ia FOREIGN KEY (template_id) REFERENCES phishing_templates (id),
  CONSTRAINT FKnqseor52lfjjx0tnrfhei9syh FOREIGN KEY (created_by_id) REFERENCES users (id),
  CONSTRAINT FKsatdia4ouyp8u32ivbg3k3q11 FOREIGN KEY (organization_id) REFERENCES organizations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE campaigns_SEQ (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE campaign_targets (
  campaign_id bigint NOT NULL,
  user_id bigint NOT NULL,
  target_order int NOT NULL,
  PRIMARY KEY (campaign_id, target_order),
  KEY FKjoquyq39c250n2q3wn1bh5k77 (user_id),
  CONSTRAINT FKjoquyq39c250n2q3wn1bh5k77 FOREIGN KEY (user_id) REFERENCES users (id),
  CONSTRAINT FKrclwq7u1xg7rn9i2nl0wh39nm FOREIGN KEY (campaign_id) REFERENCES campaigns (id),
  CONSTRAINT campaign_targets_chk_1 CHECK ((target_order >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE campaign_results (
  id bigint NOT NULL,
  clickedAt datetime(6) DEFAULT NULL,
  completedAt datetime(6) DEFAULT NULL,
  deliveryStartedAt datetime(6) DEFAULT NULL,
  deliveryStatus enum('FAILED','PENDING','PROCESSING','SENT','UNKNOWN') DEFAULT NULL,
  emailBodyHtml longtext,
  emailSubject varchar(255) DEFAULT NULL,
  gmailMessageId varchar(255) DEFAULT NULL,
  gmailThreadId varchar(255) DEFAULT NULL,
  openedAt datetime(6) DEFAULT NULL,
  outcome enum('FAILED','SUCCESSFUL_DETECTION','UNDETERMINED') NOT NULL,
  recipientEmail varchar(255) DEFAULT NULL,
  repliedAt datetime(6) DEFAULT NULL,
  reportedAt datetime(6) DEFAULT NULL,
  senderEmail varchar(255) DEFAULT NULL,
  sentAt datetime(6) DEFAULT NULL,
  state enum('COMPLETED','PENDING','SENT') NOT NULL,
  trackingToken varchar(255) DEFAULT NULL,
  version bigint NOT NULL,
  campaign_id bigint NOT NULL,
  target_id bigint NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_campaign_result_target (campaign_id, target_id),
  UNIQUE KEY UKpytwn4xu73ldmga5lr980osuh (trackingToken),
  KEY FK1el1dcruvb7fjgp4po7i9ast3 (target_id),
  CONSTRAINT FK1el1dcruvb7fjgp4po7i9ast3 FOREIGN KEY (target_id) REFERENCES users (id),
  CONSTRAINT FKq1dcf89xt9hnxmr8kmyja7gkk FOREIGN KEY (campaign_id) REFERENCES campaigns (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE campaign_results_SEQ (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE reply_conversations (
  id bigint NOT NULL,
  version bigint NOT NULL,
  result_id bigint NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_reply_conversation_result (result_id),
  CONSTRAINT FKrg1ah094qing0mampkrjbhpwp FOREIGN KEY (result_id) REFERENCES campaign_results (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE reply_conversations_SEQ (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE conversation_turns (
  id bigint NOT NULL,
  createdAt datetime(6) NOT NULL,
  gmailMessageId varchar(255) DEFAULT NULL,
  role enum('FROM_AI','FROM_TARGET') NOT NULL,
  text longtext NOT NULL,
  conversation_id bigint DEFAULT NULL,
  turn_order int DEFAULT NULL,
  PRIMARY KEY (id),
  KEY FK19kqc70m9tvapw47umijfrt2k (conversation_id),
  CONSTRAINT FK19kqc70m9tvapw47umijfrt2k FOREIGN KEY (conversation_id) REFERENCES reply_conversations (id),
  CONSTRAINT conversation_turns_chk_1 CHECK ((turn_order >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE conversation_turns_SEQ (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE gmail_connections (
  id bigint NOT NULL,
  connectedAt datetime(6) NOT NULL,
  encryptedRefreshToken tinytext NOT NULL,
  grantedScopes varchar(2048) NOT NULL,
  purpose enum('REPORTS','SENDER') NOT NULL,
  organization_id bigint NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_gmail_connection_org_purpose (organization_id, purpose),
  CONSTRAINT FKd8mssrp9l4t4djki6kehf16h6 FOREIGN KEY (organization_id) REFERENCES organizations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE gmail_connections_SEQ (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE gmail_pending_authorizations (
  id bigint NOT NULL,
  expiresAt datetime(6) NOT NULL,
  organizationId bigint NOT NULL,
  purpose enum('REPORTS','SENDER') NOT NULL,
  state varchar(64) NOT NULL,
  userId bigint NOT NULL,
  verifier varchar(128) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY UKs9w4eg3tsvaowiuq6pte7k6tk (state)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE gmail_pending_authorizations_SEQ (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE organization_ai_settings (
  organization_id bigint NOT NULL,
  geminiModel varchar(255) NOT NULL,
  maxGenerationAttempts int NOT NULL,
  maxReplies int NOT NULL,
  PRIMARY KEY (organization_id),
  CONSTRAINT FK4a8sglwa14686f4pxk7tcao4i FOREIGN KEY (organization_id) REFERENCES organizations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE trainings (
  id bigint NOT NULL,
  active bit(1) NOT NULL,
  createdAt datetime(6) NOT NULL,
  description longtext,
  learningContent longtext,
  materialUrl varchar(255) DEFAULT NULL,
  title varchar(255) NOT NULL,
  version bigint NOT NULL,
  creator_id bigint NOT NULL,
  organization_id bigint NOT NULL,
  PRIMARY KEY (id),
  KEY FKg6xicwxiccg7a9glu6qe3jkta (creator_id),
  KEY FKrbkwhfy1qiaafu671qfqu35ch (organization_id),
  CONSTRAINT FKg6xicwxiccg7a9glu6qe3jkta FOREIGN KEY (creator_id) REFERENCES users (id),
  CONSTRAINT FKrbkwhfy1qiaafu671qfqu35ch FOREIGN KEY (organization_id) REFERENCES organizations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE trainings_SEQ (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE training_assignments (
  id bigint NOT NULL,
  assignedAt datetime(6) NOT NULL,
  completedAt datetime(6) DEFAULT NULL,
  materialAcknowledgedAt datetime(6) DEFAULT NULL,
  version bigint NOT NULL,
  assigned_by_id bigint NOT NULL,
  employee_id bigint NOT NULL,
  training_id bigint NOT NULL,
  PRIMARY KEY (id),
  KEY FKidiai0jbtcwuyb6ceg0ksmlpd (assigned_by_id),
  KEY FKpdblf552xyg1s1gftqqi02gh0 (employee_id),
  KEY FKt2o1omxtaupnmass604dvtm6w (training_id),
  CONSTRAINT FKidiai0jbtcwuyb6ceg0ksmlpd FOREIGN KEY (assigned_by_id) REFERENCES users (id),
  CONSTRAINT FKpdblf552xyg1s1gftqqi02gh0 FOREIGN KEY (employee_id) REFERENCES users (id),
  CONSTRAINT FKt2o1omxtaupnmass604dvtm6w FOREIGN KEY (training_id) REFERENCES trainings (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE training_assignments_SEQ (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE training_ratings (
  id bigint NOT NULL,
  commentText longtext,
  createdAt datetime(6) NOT NULL,
  score int NOT NULL,
  version bigint NOT NULL,
  assignment_id bigint NOT NULL,
  reviewer_id bigint NOT NULL,
  training_id bigint NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY UKksf7c7bx6nvuhpalmaqleq8rf (reviewer_id, training_id),
  UNIQUE KEY UKnttwwnjhhhu36utaj90mec40s (assignment_id),
  KEY FK1xe1a784yqc4vdfxh5lyr3boy (training_id),
  CONSTRAINT FK1xe1a784yqc4vdfxh5lyr3boy FOREIGN KEY (training_id) REFERENCES trainings (id),
  CONSTRAINT FK6ib8depysofg0578av9r5ofm4 FOREIGN KEY (reviewer_id) REFERENCES users (id),
  CONSTRAINT FKa4fbyo2gll2xrxpwt4vpynjo1 FOREIGN KEY (assignment_id) REFERENCES training_assignments (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE training_ratings_SEQ (
  next_val bigint DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------------------------------------------------------------------
-- Id sequences
-- ---------------------------------------------------------------------
-- Users and templates: new ids start at 1000 (SequenceOrAssignedIdGenerator),
-- above the hand-picked seed ids below.
INSERT INTO users_seq (next_val) VALUES (1000);
INSERT INTO phishing_templates_seq (next_val) VALUES (1000);
-- The other tables use Hibernate's pooled generator (50 ids per fetch), so the
-- value is set well above the seed ids to keep new rows from colliding.
INSERT INTO campaigns_SEQ (next_val) VALUES (1001);
INSERT INTO campaign_results_SEQ (next_val) VALUES (1001);
INSERT INTO reply_conversations_SEQ (next_val) VALUES (1001);
INSERT INTO conversation_turns_SEQ (next_val) VALUES (1001);
INSERT INTO gmail_connections_SEQ (next_val) VALUES (1001);
INSERT INTO gmail_pending_authorizations_SEQ (next_val) VALUES (1001);
INSERT INTO user_sessions_SEQ (next_val) VALUES (1001);
INSERT INTO trainings_SEQ (next_val) VALUES (1001);
INSERT INTO training_assignments_SEQ (next_val) VALUES (1001);
INSERT INTO training_ratings_SEQ (next_val) VALUES (1001);

-- ---------------------------------------------------------------------
-- Mock data: organisations
-- ---------------------------------------------------------------------
-- 1 = main demo organisation, 2 = second organisation (isolation demo).
INSERT INTO organizations (id) VALUES (1), (2);

-- ---------------------------------------------------------------------
-- Mock data: users (credentials in database/README.md)
-- ---------------------------------------------------------------------
-- Password per role:
--   CYBERSECURITY_MANAGER  -> Manager123!
--   CYBERSECURITY_ANALYST  -> Analyst123!
--   CYBERSECURITY_ENGINEER -> Engineer123!
--   EMPLOYEE               -> Employee123!
SET @manager_hash  = 'pbkdf2-sha256$600000$7gOrLBjs7pC+8JFT8miZWA==$uqh0ukRwpyACMSIqEbfdObOg7OLyDwmbqqHRJJczh4Q=';
SET @analyst_hash  = 'pbkdf2-sha256$600000$kdBdsIo3gmBHUZVK3klmVw==$BhvxfkOVTxS2KgDtT6s5vAfVJTRbuFaXV640vnqkP60=';
SET @engineer_hash = 'pbkdf2-sha256$600000$5wxMyemufHb95F4UIE4Aiw==$kFGGyopwMIqXtMmlHCeVY+z6mBO7J48KsLnuPkA6rjI=';
SET @employee_hash = 'pbkdf2-sha256$600000$4WzIVzBXdY7g182gfhB0DQ==$vyvbrSQf93U06a5OfKhLV7INL0BgwwMY2SHvtN3rxR8=';

INSERT INTO users (id, name, surname, email, passwordHash, role, organization_id, createdAt, lastLoginAt, deactivatedAt) VALUES
  -- Organisation 1
  (1,  'Marius',  'Kazlauskas',  'manager@demo-org.test',   @manager_hash,  'CYBERSECURITY_MANAGER',  1, '2026-09-01 08:00:00', NULL, NULL),
  (2,  'Asta',    'Petrauskienė','analyst@demo-org.test',   @analyst_hash,  'CYBERSECURITY_ANALYST',  1, '2026-09-01 08:05:00', NULL, NULL),
  (3,  'Tomas',   'Jankauskas',  'engineer@demo-org.test',  @engineer_hash, 'CYBERSECURITY_ENGINEER', 1, '2026-09-01 08:10:00', NULL, NULL),
  (4,  'Rūta',    'Vasiliauskaitė','employee1@demo-org.test', @employee_hash, 'EMPLOYEE',             1, '2026-09-02 09:00:00', NULL, NULL),
  (5,  'Jonas',   'Žukauskas',   'employee2@demo-org.test', @employee_hash, 'EMPLOYEE',               1, '2026-09-02 09:05:00', NULL, NULL),
  (6,  'Eglė',    'Butkutė',     'employee3@demo-org.test', @employee_hash, 'EMPLOYEE',               1, '2026-09-02 09:10:00', NULL, NULL),
  -- Deactivated: sign-in is refused, the row is kept as evidence.
  (7,  'Paulius', 'Stankevičius','former.employee@demo-org.test', @employee_hash, 'EMPLOYEE',         1, '2026-09-02 09:15:00', NULL, '2026-11-01 17:00:00'),
  -- Organisation 2: one user per role, so every role can be compared across the two organisations.
  (8,  'Laura',   'Navickienė',  'manager@other-org.test',  @manager_hash,  'CYBERSECURITY_MANAGER',  2, '2026-09-10 08:00:00', NULL, NULL),
  (9,  'Darius',  'Urbonas',     'employee@other-org.test', @employee_hash, 'EMPLOYEE',               2, '2026-09-10 08:05:00', NULL, NULL),
  (10, 'Inga',    'Mockienė',    'analyst@other-org.test',  @analyst_hash,  'CYBERSECURITY_ANALYST',  2, '2026-09-10 08:10:00', NULL, NULL),
  (11, 'Andrius', 'Paulauskas',  'engineer@other-org.test', @engineer_hash, 'CYBERSECURITY_ENGINEER', 2, '2026-09-10 08:15:00', NULL, NULL);

-- ---------------------------------------------------------------------
-- Mock data: phishing templates (created by the engineer)
-- ---------------------------------------------------------------------
-- {{link}} is replaced with each recipient's tracking link when a campaign
-- is sent.
INSERT INTO phishing_templates (id, name, description, subject, bodyHtml, landingPageUrl, difficulty, createdAt, updatedAt, created_by_id, archivedAt) VALUES
(1, 'Drive storage almost full',
 'Storage-full warning with a 24-hour deadline and a generic greeting.',
 'Your storage is almost full',
 '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background-color:#f5f5f5;margin:0;padding:24px 0;">
  <tr><td align="center">
    <table role="presentation" width="600" cellpadding="0" cellspacing="0" style="background-color:#ffffff;border:1px solid #e0e0e0;border-radius:8px;font-family:Arial,Helvetica,sans-serif;color:#202124;">
      <tr><td style="padding:24px 32px 16px 32px;border-bottom:1px solid #eeeeee;">
        <span style="font-size:20px;font-weight:bold;color:#1a73e8;">Drive</span>
        <span style="font-size:20px;color:#5f6368;">&nbsp;Storage</span>
      </td></tr>
      <tr><td style="padding:32px;">
        <h1 style="font-size:20px;font-weight:normal;margin:0 0 16px 0;">Your storage is almost full</h1>
        <p style="font-size:14px;line-height:22px;margin:0 0 16px 0;color:#3c4043;">Hello,</p>
        <p style="font-size:14px;line-height:22px;margin:0 0 16px 0;color:#3c4043;">Your account is using <strong>14.8 GB of 15 GB</strong>. Once you reach your limit you will not be able to receive new files, and documents that have not been backed up may be removed within 24 hours.</p>
        <p style="font-size:14px;line-height:22px;margin:0 0 24px 0;color:#3c4043;">Review your files and free up space to keep your account active.</p>
        <table role="presentation" cellpadding="0" cellspacing="0" style="margin:0 0 24px 0;"><tr>
          <td style="background-color:#1a73e8;border-radius:4px;"><a href="{{link}}" style="display:inline-block;padding:12px 28px;font-size:14px;font-weight:bold;color:#ffffff;text-decoration:none;">Review storage</a></td>
        </tr></table>
        <p style="font-size:12px;line-height:18px;margin:0;color:#5f6368;">If the button does not work, copy and paste this link into your browser:<br><a href="{{link}}" style="color:#1a73e8;">{{link}}</a></p>
      </td></tr>
      <tr><td style="padding:16px 32px 24px 32px;border-top:1px solid #eeeeee;">
        <p style="font-size:12px;line-height:18px;margin:0;color:#9aa0a6;">You received this message because automatic backup is enabled for your account. This is a security awareness exercise.</p>
      </td></tr>
    </table>
  </td></tr>
</table>',
 'https://drive-storage-review.example/login', 'EASY',
 '2026-09-05 10:00:00', '2026-09-05 10:00:00', 3, NULL),

(2, 'IT: password expires today',
 'Internal IT notice asking the reader to keep their current password.',
 'Action required: your password expires today',
 '<div style="font-family:Arial,Helvetica,sans-serif;font-size:14px;line-height:22px;color:#222;max-width:600px;">
  <p>Dear colleague,</p>
  <p>Our records show that your network password expires <strong>today at 17:00</strong>. After that time you will lose access to e-mail, VPN and shared drives until the IT service desk resets it.</p>
  <p>To keep your current password, confirm it on the self-service portal:</p>
  <p><a href="{{link}}" style="background:#0b5cad;color:#fff;padding:10px 22px;text-decoration:none;border-radius:3px;">Keep my password</a></p>
  <p>Thank you,<br>IT Service Desk</p>
  <p style="font-size:11px;color:#888;">This is an automated message. Please do not reply.</p>
</div>',
 'https://it-selfservice-portal.example/keep-password', 'MEDIUM',
 '2026-09-06 11:00:00', '2026-09-06 11:00:00', 3, NULL),

(3, 'Supplier: updated bank details on invoice',
 'Plausible supplier e-mail with a shared invoice and changed payment details.',
 'RE: Invoice INV-2026-1184 - updated payment details',
 '<div style="font-family:Calibri,Arial,sans-serif;font-size:14px;line-height:21px;color:#1f1f1f;max-width:620px;">
  <p>Hi,</p>
  <p>Following up on last week''s order. Our bank has changed, so the attached invoice INV-2026-1184 now shows the new account details. Could you make sure accounts payable uses them for this and future payments?</p>
  <p>The invoice is shared through our document portal:<br><a href="{{link}}">INV-2026-1184.pdf (148 KB)</a></p>
  <p>Let me know if anything is unclear. We would appreciate payment by Friday to avoid a late fee.</p>
  <p>Kind regards,<br>Greta Mockutė<br>Accounts Receivable<br>Baltic Office Supplies UAB<br>+370 600 00000</p>
</div>',
 'https://docs-share-portal.example/inv-2026-1184', 'HARD',
 '2026-09-07 12:00:00', '2026-09-12 09:30:00', 3, NULL),

(4, 'Parcel delivery failed (archived)',
 'Old courier template, withdrawn from new campaigns.',
 'We could not deliver your parcel',
 '<p>Hello,</p><p>We tried to deliver your parcel but nobody was home. Pay the 1.99 EUR redelivery fee to schedule a new date:</p><p><a href="{{link}}">Schedule delivery</a></p>',
 'https://parcel-redelivery.example/pay', 'EASY',
 '2026-08-20 10:00:00', '2026-08-20 10:00:00', 3, '2026-10-01 10:00:00');

-- ---------------------------------------------------------------------
-- Mock data: trainings (created and assigned by the analyst, org 1)
-- ---------------------------------------------------------------------
INSERT INTO trainings (id, version, title, description, learningContent, materialUrl, createdAt, active, creator_id, organization_id) VALUES
(1, 0, 'Recognising phishing e-mails',
 'The common signs of a phishing e-mail and what to do when you spot one.',
 'Check the sender address, not just the display name. Be wary of urgency, threats and deadlines. Hover over links before clicking and compare the real address. Never enter your password on a page you reached from an e-mail. Report suspicious messages to the security team instead of deleting them.',
 'https://www.cisa.gov/secure-our-world/recognize-and-report-phishing',
 '2026-10-01 09:00:00', b'1', 2, 1),
(2, 0, 'Invoice and payment fraud',
 'How attackers use fake invoices and changed bank details.',
 'Treat any request to change payment details as suspicious. Confirm it by phone using a number you already have, not one from the e-mail. Pressure to pay quickly is a red flag.',
 NULL,
 '2026-10-05 09:00:00', b'1', 2, 1);

INSERT INTO training_assignments (id, version, training_id, employee_id, assigned_by_id, assignedAt, materialAcknowledgedAt, completedAt) VALUES
  (1, 0, 1, 4, 2, '2026-10-02 10:00:00', '2026-10-03 14:00:00', '2026-10-03 14:20:00'),  -- completed
  (2, 0, 1, 5, 2, '2026-10-02 10:00:00', NULL, NULL),                                    -- not started
  (3, 0, 2, 4, 2, '2026-10-06 10:00:00', NULL, NULL),
  (4, 0, 2, 6, 2, '2026-10-06 10:00:00', '2026-10-07 08:30:00', NULL);                   -- material read

INSERT INTO training_ratings (id, version, assignment_id, training_id, reviewer_id, score, commentText, createdAt) VALUES
  (1, 0, 1, 1, 4, 5, 'Clear and practical examples.', '2026-10-03 14:25:00');
