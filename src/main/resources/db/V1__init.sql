CREATE TABLE seq(name TEXT PRIMARY KEY, value INTEGER NOT NULL);
INSERT INTO seq(name,value) VALUES('identity',0);
CREATE TABLE trusted(uuid TEXT PRIMARY KEY, name TEXT NOT NULL, added_by TEXT NOT NULL, added_at INTEGER NOT NULL);
CREATE TABLE citizens(
  id_number TEXT PRIMARY KEY, uuid TEXT NOT NULL, name TEXT NOT NULL, name_key TEXT NOT NULL,
  birth TEXT NOT NULL, race TEXT NOT NULL, status TEXT NOT NULL CHECK(status IN('ACTIVE','REVOKED','PERMA_REVOKED')),
  issued_at INTEGER NOT NULL, revoked_at INTEGER, revoke_reason TEXT);
CREATE UNIQUE INDEX ux_citizens_active_uuid ON citizens(uuid) WHERE status='ACTIVE';
CREATE INDEX ix_citizens_uuid ON citizens(uuid);
CREATE TABLE used_names(name_key TEXT PRIMARY KEY, name TEXT NOT NULL, id_number TEXT NOT NULL, used_at INTEGER NOT NULL);
CREATE TABLE invites(uuid TEXT PRIMARY KEY, started_by TEXT NOT NULL, created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL);
CREATE TABLE applications(
  id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, name TEXT NOT NULL, name_key TEXT NOT NULL,
  birth TEXT NOT NULL, race TEXT NOT NULL,
  status TEXT NOT NULL CHECK(status IN('PENDING','APPROVED','REJECTED','EXPIRED')),
  created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL, decided_by TEXT, decided_at INTEGER,
  reject_reason TEXT, id_number TEXT);
CREATE UNIQUE INDEX ux_app_pending ON applications(uuid) WHERE status='PENDING';
CREATE TABLE name_changes(
  id INTEGER PRIMARY KEY AUTOINCREMENT, id_number TEXT NOT NULL, old_name TEXT NOT NULL, new_name TEXT NOT NULL,
  new_key TEXT NOT NULL, status TEXT NOT NULL CHECK(status IN('PENDING','APPROVED','REJECTED','CANCELLED')),
  requested_at INTEGER NOT NULL, decided_at INTEGER, decided_by TEXT, reject_reason TEXT);
CREATE UNIQUE INDEX ux_nc_pending ON name_changes(id_number) WHERE status='PENDING';
CREATE TABLE blocks(
  id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, id_number TEXT NOT NULL, reason TEXT NOT NULL,
  created_by TEXT NOT NULL, created_at INTEGER NOT NULL, lifted_at INTEGER, lifted_by TEXT);
CREATE UNIQUE INDEX ux_block_active ON blocks(uuid) WHERE lifted_at IS NULL;
CREATE TABLE appeals(
  id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, id_number TEXT NOT NULL, text TEXT NOT NULL,
  status TEXT NOT NULL CHECK(status IN('PENDING','ACCEPTED','REJECTED')),
  created_at INTEGER NOT NULL, decided_at INTEGER, decided_by TEXT, note TEXT);
CREATE UNIQUE INDEX ux_appeal_pending ON appeals(uuid) WHERE status='PENDING';
CREATE TABLE history(
  id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, id_number TEXT, uuid TEXT,
  type TEXT NOT NULL, detail TEXT NOT NULL, actor TEXT);
CREATE INDEX ix_history_id ON history(id_number);
CREATE INDEX ix_history_uuid ON history(uuid);
CREATE TABLE audit_log(
  id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, actor TEXT, actor_name TEXT,
  action TEXT NOT NULL, target TEXT, id_number TEXT, detail TEXT NOT NULL);
CREATE TABLE identity_edits(
  id INTEGER PRIMARY KEY AUTOINCREMENT, id_number TEXT NOT NULL, staff TEXT NOT NULL, at INTEGER NOT NULL,
  before_data TEXT NOT NULL, after_data TEXT NOT NULL);
CREATE TABLE uuid_moves(
  id INTEGER PRIMARY KEY AUTOINCREMENT, id_number TEXT NOT NULL, old_uuid TEXT NOT NULL, new_uuid TEXT NOT NULL,
  admin TEXT NOT NULL, at INTEGER NOT NULL, verification TEXT NOT NULL);
CREATE TABLE notifications(id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, text TEXT NOT NULL, created_at INTEGER NOT NULL);
CREATE INDEX ix_notif_uuid ON notifications(uuid);
