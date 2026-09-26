CREATE TABLE IF NOT EXISTS users (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  username VARCHAR(64) NOT NULL UNIQUE,
  password VARCHAR(128) NOT NULL,
  phone VARCHAR(32),
  email VARCHAR(128),
  user_role VARCHAR(32),
  display_name VARCHAR(128),
  avatar_url VARCHAR(512),
  status VARCHAR(32),
  created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS user_profile_settings (
  user_id BIGINT PRIMARY KEY,
  parse_enabled INT,
  recommend_enabled INT,
  push_enabled INT,
  manual_fields_json CLOB,
  updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS documents (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  owner_user_id BIGINT,
  document_type VARCHAR(32),
  title VARCHAR(255),
  file_name VARCHAR(255),
  file_size BIGINT,
  file_url VARCHAR(512),
  status VARCHAR(32),
  parse_error VARCHAR(512),
  created_at TIMESTAMP,
  parsed_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS resumes (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT,
  owner_user_id BIGINT,
  document_id BIGINT,
  name VARCHAR(128),
  gender VARCHAR(16),
  age INT,
  phone VARCHAR(32),
  email VARCHAR(128),
  current_city VARCHAR(64),
  expected_city VARCHAR(64),
  education_level VARCHAR(64),
  major VARCHAR(128),
  work_years INT,
  work_months INT,
  expected_position VARCHAR(128),
  title VARCHAR(255),
  version_no INT,
  is_default INT,
  parsed_name VARCHAR(128),
  resume_owner_type VARCHAR(32),
  include_in_profile INT,
  deleted INT,
  parse_status VARCHAR(32),
  skills_json TEXT,
  experiences_json TEXT,
  created_at TIMESTAMP,
  updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS enterprises (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT,
  enterprise_name VARCHAR(255),
  credit_code VARCHAR(64),
  industry VARCHAR(128),
  city VARCHAR(64),
  scale VARCHAR(64),
  address VARCHAR(255),
  contact_name VARCHAR(128),
  contact_phone VARCHAR(32),
  contact_email VARCHAR(128),
  logo_url VARCHAR(512),
  description TEXT,
  tags_json TEXT,
  dna_scores_json TEXT,
  brand_story_source VARCHAR(32),
  updated_at TIMESTAMP
);

ALTER TABLE enterprises ADD scale VARCHAR(64);
ALTER TABLE enterprises ADD contact_email VARCHAR(128);
ALTER TABLE enterprises ADD logo_url VARCHAR(512);
ALTER TABLE enterprises ADD tags_json TEXT;
ALTER TABLE enterprises ADD dna_scores_json TEXT;
ALTER TABLE enterprises ADD brand_story_source VARCHAR(32);

CREATE TABLE IF NOT EXISTS jobs (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  enterprise_id BIGINT,
  document_id BIGINT,
  job_name VARCHAR(255),
  department VARCHAR(128),
  city VARCHAR(64),
  salary_min INT,
  salary_max INT,
  education_requirement VARCHAR(64),
  work_years_requirement INT,
  job_description TEXT,
  requirements TEXT,
  skills_json TEXT,
  status VARCHAR(32),
  version_no INT,
  parse_status VARCHAR(32),
  job_type VARCHAR(128),
  deleted INT,
  created_at TIMESTAMP,
  updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS applications (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  job_id BIGINT,
  resume_id BIGINT,
  user_id BIGINT,
  status VARCHAR(32),
  source VARCHAR(32),
  remark VARCHAR(512),
  match_score DOUBLE,
  match_run_id VARCHAR(64),
  engine_version VARCHAR(32),
  weight_version INT,
  eligibility_status VARCHAR(32),
  created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS messages (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  conversation_id VARCHAR(64) NOT NULL,
  application_id BIGINT,
  sender_user_id BIGINT,
  sender_type VARCHAR(32) NOT NULL,
  receiver_user_id BIGINT,
  enterprise_id BIGINT,
  content TEXT NOT NULL,
  read_status VARCHAR(32) NOT NULL,
  ai_generated INT NOT NULL DEFAULT 0,
  created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS graph_node (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  graph_type VARCHAR(32),
  owner_type VARCHAR(32),
  owner_id BIGINT,
  node_key VARCHAR(128),
  node_name VARCHAR(255),
  node_type VARCHAR(32),
  symbol_size INT,
  graph_value INT,
  properties_json TEXT,
  created_at TIMESTAMP,
  updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS graph_edge (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  graph_type VARCHAR(32),
  owner_type VARCHAR(32),
  owner_id BIGINT,
  source_node_key VARCHAR(128),
  target_node_key VARCHAR(128),
  edge_name VARCHAR(64),
  graph_value INT,
  properties_json TEXT,
  created_at TIMESTAMP,
  updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS security_logs (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  operator_id BIGINT,
  operator_name VARCHAR(128),
  action_type VARCHAR(64),
  action VARCHAR(128),
  ip_address VARCHAR(64),
  client_env VARCHAR(512),
  status VARCHAR(32),
  risk_level VARCHAR(32),
  detail TEXT,
  occurred_at TIMESTAMP,
  created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS system_settings (
  setting_key VARCHAR(128) PRIMARY KEY,
  setting_value TEXT,
  description VARCHAR(512),
  updated_by BIGINT,
  updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS system_setting_histories (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  setting_key VARCHAR(128),
  setting_value TEXT,
  action VARCHAR(32),
  updated_by BIGINT,
  created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS resume_evidence (
  evidence_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  resume_id BIGINT NOT NULL,
  evidence_type VARCHAR(64) NOT NULL,
  title VARCHAR(255), description CLOB,
  start_date VARCHAR(32), end_date VARCHAR(32), source_text CLOB, source_page INT,
  source_status VARCHAR(32), ai_confidence DOUBLE, verification_status VARCHAR(32), structured_json CLOB,
  parser_version VARCHAR(64), model_version VARCHAR(128), prompt_version VARCHAR(64), evidence_version INT NOT NULL,
  created_at TIMESTAMP, updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS job_requirement (
  requirement_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  job_id BIGINT NOT NULL, requirement_text VARCHAR(1000) NOT NULL, category VARCHAR(32) NOT NULL,
  importance VARCHAR(32) NOT NULL, local_weight INT, threshold DOUBLE, canonical_target VARCHAR(255),
  allow_related_skill INT, allow_ai_inference INT, enterprise_confirmed INT, requirement_version INT NOT NULL,
  source_text CLOB, source_status VARCHAR(32), confidence DOUBLE, required_evidence_type VARCHAR(64), structured_json CLOB,
  parser_version VARCHAR(64), model_version VARCHAR(128), prompt_version VARCHAR(64), created_at TIMESTAMP, updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS job_weight_snapshot (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  job_id BIGINT NOT NULL, version_no INT NOT NULL, skill_weight INT, project_weight INT,
  experience_weight INT, education_weight INT, city_weight INT, qualification_weight INT,
  bonus_cap DOUBLE, formula_profile VARCHAR(32), candidate_audience VARCHAR(32), audience_importance VARCHAR(32),
  min_formal_work_months INT, max_formal_work_months INT, graduation_year_from INT, graduation_year_to INT,
  status VARCHAR(32), confirmed_by BIGINT, confirmed_at TIMESTAMP, created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS match_run (
  run_id VARCHAR(64) PRIMARY KEY, resume_id BIGINT NOT NULL, job_id BIGINT NOT NULL,
  engine_version VARCHAR(32), resume_version INT, evidence_version INT, job_version INT,
  requirement_version INT, weight_version INT, algorithm_version VARCHAR(64), algorithm_snapshot_json CLOB, graph_version VARCHAR(64),
  model_version VARCHAR(128), prompt_version VARCHAR(64), eligibility_status VARCHAR(32), recommendation_tier VARCHAR(32),
  core_gap_count INT, audience_status VARCHAR(32), final_score DOUBLE,
  confidence_score DOUBLE, completeness_score DOUBLE, status VARCHAR(32), error_message CLOB,
  created_at TIMESTAMP, completed_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS requirement_evidence_link (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  run_id VARCHAR(64) NOT NULL, requirement_id BIGINT NOT NULL, evidence_id BIGINT,
  relation_type VARCHAR(32), relation_coefficient DOUBLE, source_status VARCHAR(32), confidence DOUBLE,
  model_version VARCHAR(128)
);

CREATE TABLE IF NOT EXISTS match_requirement_result (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  run_id VARCHAR(64) NOT NULL, requirement_id BIGINT NOT NULL, category VARCHAR(32), importance VARCHAR(32),
  fit_score DOUBLE, fit_status VARCHAR(32), local_weight INT, dimension_weight INT, effective_weight DOUBLE,
  contribution DOUBLE, confidence DOUBLE, formula_json CLOB, evidence_ids_json CLOB,
  explanation CLOB, gap_description CLOB, inference_status VARCHAR(32), inference_task_id BIGINT
);

CREATE TABLE IF NOT EXISTS requirement_inference_cache (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  resume_id BIGINT NOT NULL, evidence_version INT NOT NULL, job_id BIGINT,
  requirement_id BIGINT NOT NULL, requirement_version INT NOT NULL,
  supported INT, relation_type VARCHAR(32), relation_coefficient DOUBLE, confidence DOUBLE,
  explanation CLOB, evidence_ids_json CLOB, model_version VARCHAR(128), prompt_version VARCHAR(64),
  created_at TIMESTAMP, updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS requirement_inference_task (
  task_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  resume_id BIGINT NOT NULL, evidence_version INT NOT NULL, job_id BIGINT,
  requirement_id BIGINT NOT NULL, requirement_version INT NOT NULL,
  status VARCHAR(32), priority INT, retry_count INT, next_retry_at TIMESTAMP,
  error_message CLOB, created_at TIMESTAMP, updated_at TIMESTAMP, completed_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS graph_sync_task (
  task_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  owner_type VARCHAR(32), owner_id BIGINT, source_key VARCHAR(128), source_version INT, status VARCHAR(32), retry_count INT,
  error_message CLOB, created_at TIMESTAMP, completed_at TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_resume_evidence_resume_version ON resume_evidence(resume_id, evidence_version);
CREATE INDEX IF NOT EXISTS idx_job_requirement_job_version ON job_requirement(job_id, requirement_version);
CREATE INDEX IF NOT EXISTS idx_job_weight_snapshot_job_version ON job_weight_snapshot(job_id, version_no);
CREATE INDEX IF NOT EXISTS idx_match_run_pair_created ON match_run(resume_id, job_id, created_at);
CREATE INDEX IF NOT EXISTS idx_match_run_engine_created ON match_run(engine_version, created_at);
CREATE INDEX IF NOT EXISTS idx_match_requirement_run ON match_requirement_result(run_id);
CREATE INDEX IF NOT EXISTS idx_requirement_evidence_run ON requirement_evidence_link(run_id);
CREATE UNIQUE INDEX IF NOT EXISTS uk_requirement_inference_cache_version ON requirement_inference_cache(resume_id, evidence_version, requirement_id, requirement_version);
CREATE UNIQUE INDEX IF NOT EXISTS uk_requirement_inference_task_version ON requirement_inference_task(resume_id, evidence_version, requirement_id, requirement_version);
CREATE INDEX IF NOT EXISTS idx_requirement_inference_task_ready ON requirement_inference_task(status, next_retry_at, priority, created_at);
CREATE INDEX IF NOT EXISTS idx_graph_sync_status_created ON graph_sync_task(status, created_at);
CREATE INDEX IF NOT EXISTS idx_graph_sync_source_key_status ON graph_sync_task(owner_type, source_key, status);
CREATE INDEX IF NOT EXISTS idx_applications_match_run ON applications(match_run_id);
