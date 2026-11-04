-- Chosen RFC identity is immutable; Gmail can rewrite it (MVP-01 live finding).
alter table OutboundJob add column observed_message_id varchar(512) /*! COLLATE utf8mb4_bin */;
alter table OutboundJob add column request_mailbox_id varchar(128);
alter table OutboundJob add column send_thread_id varchar(128);
alter table OutboundJob add column in_reply_to varchar(512);
alter table OutboundJob add column mime_base64 longtext;
alter table OutboundJob add column review_required bit not null default 0;
