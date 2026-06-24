PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS users (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  username TEXT NOT NULL UNIQUE,
  email TEXT NOT NULL UNIQUE,
  password_hash TEXT NOT NULL,
  role TEXT NOT NULL DEFAULT 'user',
  status INTEGER NOT NULL DEFAULT 1,
  last_login_at DATETIME,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted_at DATETIME
);

CREATE INDEX IF NOT EXISTS idx_users_status ON users(status);
CREATE INDEX IF NOT EXISTS idx_users_role ON users(role);

CREATE TABLE IF NOT EXISTS chat_messages (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL,
  role TEXT NOT NULL CHECK(role IN ('user', 'assistant', 'system')),
  content TEXT NOT NULL,
  emotion TEXT,
  action TEXT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted_at DATETIME,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_chat_messages_user_id ON chat_messages(user_id);
CREATE INDEX IF NOT EXISTS idx_chat_messages_created_at ON chat_messages(created_at);

CREATE TABLE IF NOT EXISTS user_configs (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL UNIQUE,
  ai_base_url TEXT,
  ai_api_key TEXT,
  ai_model TEXT,
  ai_timeout_ms INTEGER DEFAULT 30000,
  ai_system_prompt TEXT,
  asr_engine TEXT DEFAULT 'local',
  asr_app_id TEXT,
  asr_token TEXT,
  asr_address TEXT,
  asr_uri TEXT,
  asr_resource_id TEXT,
  tts_app_id TEXT,
  tts_token TEXT,
  tts_address TEXT,
  tts_uri TEXT,
  tts_resource_id TEXT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS memories (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL UNIQUE,
  memory_text TEXT NOT NULL DEFAULT '',
  summary TEXT NOT NULL DEFAULT '',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS characters (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name TEXT NOT NULL,
  description TEXT,
  cover_url TEXT,
  model_url TEXT NOT NULL,
  version TEXT NOT NULL DEFAULT '1.0.0',
  is_public INTEGER NOT NULL DEFAULT 1,
  status INTEGER NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted_at DATETIME
);

CREATE INDEX IF NOT EXISTS idx_characters_public_status ON characters(is_public, status);

CREATE TABLE IF NOT EXISTS token_blacklist (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  token TEXT NOT NULL UNIQUE,
  expired_at DATETIME NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_token_blacklist_expired_at ON token_blacklist(expired_at);

CREATE TRIGGER IF NOT EXISTS trg_users_updated_at
AFTER UPDATE ON users
FOR EACH ROW
BEGIN
  UPDATE users SET updated_at = CURRENT_TIMESTAMP WHERE id = OLD.id;
END;

CREATE TRIGGER IF NOT EXISTS trg_user_configs_updated_at
AFTER UPDATE ON user_configs
FOR EACH ROW
BEGIN
  UPDATE user_configs SET updated_at = CURRENT_TIMESTAMP WHERE id = OLD.id;
END;

CREATE TRIGGER IF NOT EXISTS trg_memories_updated_at
AFTER UPDATE ON memories
FOR EACH ROW
BEGIN
  UPDATE memories SET updated_at = CURRENT_TIMESTAMP WHERE id = OLD.id;
END;

CREATE TRIGGER IF NOT EXISTS trg_characters_updated_at
AFTER UPDATE ON characters
FOR EACH ROW
BEGIN
  UPDATE characters SET updated_at = CURRENT_TIMESTAMP WHERE id = OLD.id;
END;

-- 默认管理员：admin / admin123456
INSERT INTO users (username, email, password_hash, role, status, deleted_at)
VALUES ('admin', 'admin@hiru.local', 'fa7ffef3cdb0569fc2debc3ccb20bc4fbf2ca0279ad9ee39dcc8a9906c8a2740', 'admin', 1, NULL)
ON CONFLICT(username) DO UPDATE SET
  password_hash = excluded.password_hash,
  role = 'admin',
  status = 1,
  deleted_at = NULL;

INSERT OR IGNORE INTO characters (name, description, cover_url, model_url, version, is_public, status)
VALUES ('Hiyori', '默认 Live2D 角色', '', '/models/hiyori_pro_t11.zip', '1.0.0', 1, 1);

-- === P0 新增表 ===

-- 设备黑名单
CREATE TABLE IF NOT EXISTS device_blacklist (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id TEXT NOT NULL UNIQUE,
  user_id INTEGER,
  reason TEXT,
  blocked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE SET NULL
);

-- WebSocket 连接记录（用于管理后台监控）
CREATE TABLE IF NOT EXISTS ws_connections (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL,
  device_id TEXT,
  device_model TEXT,
  android_version TEXT,
  connected_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  disconnected_at DATETIME,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_ws_connections_user_id ON ws_connections(user_id);
CREATE INDEX IF NOT EXISTS idx_ws_connections_connected_at ON ws_connections(connected_at);

-- 异常日志表
CREATE TABLE IF NOT EXISTS error_logs (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER,
  type TEXT NOT NULL,
  message TEXT NOT NULL,
  detail TEXT,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS idx_error_logs_type ON error_logs(type);
CREATE INDEX IF NOT EXISTS idx_error_logs_created_at ON error_logs(created_at);

-- LLM 配置表
CREATE TABLE IF NOT EXISTS llm_config (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  temperature REAL NOT NULL DEFAULT 0.7,
  max_tokens INTEGER NOT NULL DEFAULT 1024,
  system_prompt TEXT NOT NULL DEFAULT '',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT OR IGNORE INTO llm_config (id, temperature, max_tokens, system_prompt) VALUES (1, 0.7, 1024, '你是Live2D陪伴数字人，回答简短口语化。输出严格JSON格式，禁止额外话术。字段：reply_text回复文本、emotion仅支持funny/sad/happy/surprise/thinking、intensity0.1-1.0、emotion_duration毫秒级表情时长。');
