-- Existing completed campaigns retain unknown completion metadata; do not invent history.
alter table Campaign add column completedAt datetime(6);
alter table Campaign add column completionReason varchar(255);
