package com.example.aimatch.config;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(0)
public class DatabaseCompatibilityMigrator implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DatabaseCompatibilityMigrator.class);

    private final DataSource dataSource;

    public DatabaseCompatibilityMigrator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        createTableIfMissing("""
                CREATE TABLE system_settings (
                  setting_key VARCHAR(128) PRIMARY KEY,
                  setting_value CLOB,
                  description VARCHAR(512),
                  updated_by BIGINT,
                  updated_at TIMESTAMP
                )
                """, "system_settings");
        createTableIfMissing("""
                CREATE TABLE system_setting_histories (
                  id BIGINT IDENTITY(1,1) PRIMARY KEY,
                  setting_key VARCHAR(128),
                  setting_value CLOB,
                  action VARCHAR(32),
                  updated_by BIGINT,
                  created_at TIMESTAMP
                )
                """, "system_setting_histories");
        createTableIfMissing("""
                CREATE TABLE resume_evidence (
                  evidence_id BIGINT IDENTITY(1,1) PRIMARY KEY,
                  resume_id BIGINT NOT NULL,
                  evidence_type VARCHAR(64) NOT NULL,
                  title VARCHAR(255),
                  description CLOB,
                  start_date VARCHAR(32),
                  end_date VARCHAR(32),
                  source_text CLOB,
                  source_page INT,
                  source_status VARCHAR(32),
                  ai_confidence DOUBLE,
                  verification_status VARCHAR(32),
                  structured_json CLOB,
                  parser_version VARCHAR(64),
                  model_version VARCHAR(128),
                  prompt_version VARCHAR(64),
                  evidence_version INT NOT NULL,
                  created_at TIMESTAMP,
                  updated_at TIMESTAMP
                )
                """, "resume_evidence");
        createTableIfMissing("""
                CREATE TABLE job_requirement (
                  requirement_id BIGINT IDENTITY(1,1) PRIMARY KEY,
                  job_id BIGINT NOT NULL,
                  requirement_text VARCHAR(1000) NOT NULL,
                  category VARCHAR(32) NOT NULL,
                  importance VARCHAR(32) NOT NULL,
                  local_weight INT,
                  threshold DOUBLE,
                  canonical_target VARCHAR(255),
                  allow_related_skill INT,
                  allow_ai_inference INT,
                  enterprise_confirmed INT,
                  requirement_version INT NOT NULL,
                  source_text CLOB,
                  source_status VARCHAR(32),
                  confidence DOUBLE,
                  required_evidence_type VARCHAR(64),
                  structured_json CLOB,
                  parser_version VARCHAR(64),
                  model_version VARCHAR(128),
                  prompt_version VARCHAR(64),
                  created_at TIMESTAMP,
                  updated_at TIMESTAMP
                )
                """, "job_requirement");
        createTableIfMissing("""
                CREATE TABLE job_weight_snapshot (
                  id BIGINT IDENTITY(1,1) PRIMARY KEY,
                  job_id BIGINT NOT NULL,
                  version_no INT NOT NULL,
                  skill_weight INT,
                  project_weight INT,
                  experience_weight INT,
                  education_weight INT,
                  city_weight INT,
                  qualification_weight INT,
                  bonus_cap DOUBLE,
                  formula_profile VARCHAR(32),
                  candidate_audience VARCHAR(32),
                  audience_importance VARCHAR(32),
                  min_formal_work_months INT,
                  max_formal_work_months INT,
                  graduation_year_from INT,
                  graduation_year_to INT,
                  status VARCHAR(32),
                  confirmed_by BIGINT,
                  confirmed_at TIMESTAMP,
                  created_at TIMESTAMP
                )
                """, "job_weight_snapshot");
        createTableIfMissing("""
                CREATE TABLE match_run (
                  run_id VARCHAR(64) PRIMARY KEY,
                  resume_id BIGINT NOT NULL,
                  job_id BIGINT NOT NULL,
                  engine_version VARCHAR(32),
                  resume_version INT,
                  evidence_version INT,
                  job_version INT,
                  requirement_version INT,
                  weight_version INT,
                  algorithm_version VARCHAR(64),
                  algorithm_snapshot_json CLOB,
                  graph_version VARCHAR(64),
                  model_version VARCHAR(128),
                  prompt_version VARCHAR(64),
                  eligibility_status VARCHAR(32),
                  recommendation_tier VARCHAR(32),
                  core_gap_count INT,
                  audience_status VARCHAR(32),
                  final_score DOUBLE,
                  confidence_score DOUBLE,
                  completeness_score DOUBLE,
                  status VARCHAR(32),
                  error_message CLOB,
                  created_at TIMESTAMP,
                  completed_at TIMESTAMP
                )
                """, "match_run");
        createTableIfMissing("""
                CREATE TABLE requirement_evidence_link (
                  id BIGINT IDENTITY(1,1) PRIMARY KEY,
                  run_id VARCHAR(64) NOT NULL,
                  requirement_id BIGINT NOT NULL,
                  evidence_id BIGINT,
                  relation_type VARCHAR(32),
                  relation_coefficient DOUBLE,
                  source_status VARCHAR(32),
                  confidence DOUBLE,
                  model_version VARCHAR(128)
                )
                """, "requirement_evidence_link");
        createTableIfMissing("""
                CREATE TABLE match_requirement_result (
                  id BIGINT IDENTITY(1,1) PRIMARY KEY,
                  run_id VARCHAR(64) NOT NULL,
                  requirement_id BIGINT NOT NULL,
                  category VARCHAR(32),
                  importance VARCHAR(32),
                  fit_score DOUBLE,
                  fit_status VARCHAR(32),
                  local_weight INT,
                  dimension_weight INT,
                  effective_weight DOUBLE,
                  contribution DOUBLE,
                  confidence DOUBLE,
                  formula_json CLOB,
                  evidence_ids_json CLOB,
                  explanation CLOB,
                  gap_description CLOB
                )
                """, "match_requirement_result");
        createTableIfMissing("""
                CREATE TABLE graph_sync_task (
                  task_id BIGINT IDENTITY(1,1) PRIMARY KEY,
                  owner_type VARCHAR(32),
                  owner_id BIGINT,
                  source_key VARCHAR(128),
                  source_version INT,
                  status VARCHAR(32),
                  retry_count INT,
                  error_message CLOB,
                  created_at TIMESTAMP,
                  completed_at TIMESTAMP
                )
                """, "graph_sync_task");
        createTableIfMissing("""
                CREATE TABLE requirement_inference_cache (
                  id BIGINT IDENTITY(1,1) PRIMARY KEY,
                  resume_id BIGINT NOT NULL,
                  evidence_version INT NOT NULL,
                  job_id BIGINT,
                  requirement_id BIGINT NOT NULL,
                  requirement_version INT NOT NULL,
                  supported INT,
                  relation_type VARCHAR(32),
                  relation_coefficient DOUBLE,
                  confidence DOUBLE,
                  explanation CLOB,
                  evidence_ids_json CLOB,
                  model_version VARCHAR(128),
                  prompt_version VARCHAR(64),
                  created_at TIMESTAMP,
                  updated_at TIMESTAMP
                )
                """, "requirement_inference_cache");
        createTableIfMissing("""
                CREATE TABLE requirement_inference_task (
                  task_id BIGINT IDENTITY(1,1) PRIMARY KEY,
                  resume_id BIGINT NOT NULL,
                  evidence_version INT NOT NULL,
                  job_id BIGINT,
                  requirement_id BIGINT NOT NULL,
                  requirement_version INT NOT NULL,
                  status VARCHAR(32),
                  priority INT,
                  retry_count INT,
                  next_retry_at TIMESTAMP,
                  error_message CLOB,
                  created_at TIMESTAMP,
                  updated_at TIMESTAMP,
                  completed_at TIMESTAMP
                )
                """, "requirement_inference_task");
        addColumnIfMissing("ALTER TABLE resumes ADD work_months INT", "work_months");
        addColumnIfMissing("ALTER TABLE resumes ADD title VARCHAR(255)", "title");
        addColumnIfMissing("ALTER TABLE resumes ADD version_no INT", "version_no");
        addColumnIfMissing("ALTER TABLE resumes ADD is_default INT", "is_default");
        addColumnIfMissing("ALTER TABLE resumes ADD parse_status VARCHAR(32)", "parse_status");
        addColumnIfMissing("ALTER TABLE resumes ADD created_at TIMESTAMP", "created_at");
        addColumnIfMissing("ALTER TABLE resumes ADD parsed_name VARCHAR(128)", "parsed_name");
        addColumnIfMissing("ALTER TABLE resumes ADD owner_user_id BIGINT", "owner_user_id");
        addColumnIfMissing("ALTER TABLE resumes ADD resume_owner_type VARCHAR(32)", "resume_owner_type");
        addColumnIfMissing("ALTER TABLE resumes ADD include_in_profile INT", "include_in_profile");
        addColumnIfMissing("ALTER TABLE resumes ADD deleted INT", "deleted");
        addColumnIfMissing("ALTER TABLE jobs ADD version_no INT", "job_version_no");
        addColumnIfMissing("ALTER TABLE jobs ADD parse_status VARCHAR(32)", "job_parse_status");
        addColumnIfMissing("ALTER TABLE jobs ADD job_type VARCHAR(128)", "job_type");
        addColumnIfMissing("ALTER TABLE jobs ADD deleted INT", "job_deleted");
        addColumnIfMissing("ALTER TABLE jobs ADD updated_at TIMESTAMP", "job_updated_at");
        addColumnIfMissing("ALTER TABLE job_weight_snapshot ADD formula_profile VARCHAR(32)", "job_weight_formula_profile");
        addColumnIfMissing("ALTER TABLE job_weight_snapshot ADD candidate_audience VARCHAR(32)", "job_weight_candidate_audience");
        addColumnIfMissing("ALTER TABLE job_weight_snapshot ADD audience_importance VARCHAR(32)", "job_weight_audience_importance");
        addColumnIfMissing("ALTER TABLE job_weight_snapshot ADD min_formal_work_months INT", "job_weight_min_formal_months");
        addColumnIfMissing("ALTER TABLE job_weight_snapshot ADD max_formal_work_months INT", "job_weight_max_formal_months");
        addColumnIfMissing("ALTER TABLE job_weight_snapshot ADD graduation_year_from INT", "job_weight_graduation_from");
        addColumnIfMissing("ALTER TABLE job_weight_snapshot ADD graduation_year_to INT", "job_weight_graduation_to");
        addColumnIfMissing("ALTER TABLE match_run ADD algorithm_snapshot_json CLOB", "match_run_algorithm_snapshot");
        addColumnIfMissing("ALTER TABLE match_run ADD recommendation_tier VARCHAR(32)", "match_run_recommendation_tier");
        addColumnIfMissing("ALTER TABLE match_run ADD core_gap_count INT", "match_run_core_gap_count");
        addColumnIfMissing("ALTER TABLE match_run ADD audience_status VARCHAR(32)", "match_run_audience_status");
        addColumnIfMissing("ALTER TABLE applications ADD match_run_id VARCHAR(64)", "application_match_run_id");
        addColumnIfMissing("ALTER TABLE applications ADD engine_version VARCHAR(32)", "application_engine_version");
        addColumnIfMissing("ALTER TABLE applications ADD weight_version INT", "application_weight_version");
        addColumnIfMissing("ALTER TABLE applications ADD eligibility_status VARCHAR(32)", "application_eligibility_status");
        addColumnIfMissing("ALTER TABLE graph_sync_task ADD source_key VARCHAR(128)", "graph_sync_source_key");
        addColumnIfMissing("ALTER TABLE match_requirement_result ADD inference_status VARCHAR(32)", "match_requirement_inference_status");
        addColumnIfMissing("ALTER TABLE match_requirement_result ADD inference_task_id BIGINT", "match_requirement_inference_task_id");
        createIndexIfMissing("CREATE INDEX idx_resume_evidence_resume_version ON resume_evidence(resume_id, evidence_version)", "idx_resume_evidence_resume_version");
        createIndexIfMissing("CREATE INDEX idx_job_requirement_job_version ON job_requirement(job_id, requirement_version)", "idx_job_requirement_job_version");
        createIndexIfMissing("CREATE INDEX idx_job_weight_snapshot_job_version ON job_weight_snapshot(job_id, version_no)", "idx_job_weight_snapshot_job_version");
        createIndexIfMissing("CREATE INDEX idx_match_run_pair_created ON match_run(resume_id, job_id, created_at)", "idx_match_run_pair_created");
        createIndexIfMissing("CREATE INDEX idx_match_run_engine_created ON match_run(engine_version, created_at)", "idx_match_run_engine_created");
        createIndexIfMissing("CREATE INDEX idx_match_requirement_run ON match_requirement_result(run_id)", "idx_match_requirement_run");
        createIndexIfMissing("CREATE INDEX idx_requirement_evidence_run ON requirement_evidence_link(run_id)", "idx_requirement_evidence_run");
        createIndexIfMissing("CREATE UNIQUE INDEX uk_requirement_inference_cache_version ON requirement_inference_cache(resume_id, evidence_version, requirement_id, requirement_version)", "uk_requirement_inference_cache_version");
        createIndexIfMissing("CREATE UNIQUE INDEX uk_requirement_inference_task_version ON requirement_inference_task(resume_id, evidence_version, requirement_id, requirement_version)", "uk_requirement_inference_task_version");
        createIndexIfMissing("CREATE INDEX idx_requirement_inference_task_ready ON requirement_inference_task(status, next_retry_at, priority, created_at)", "idx_requirement_inference_task_ready");
        createIndexIfMissing("CREATE INDEX idx_graph_sync_status_created ON graph_sync_task(status, created_at)", "idx_graph_sync_status_created");
        createIndexIfMissing("CREATE INDEX idx_graph_sync_source_key_status ON graph_sync_task(owner_type, source_key, status)", "idx_graph_sync_source_key_status");
        createIndexIfMissing("CREATE INDEX idx_applications_match_run ON applications(match_run_id)", "idx_applications_match_run");
    }

    private void createTableIfMissing(String sql, String tableName) {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
            log.info("Database compatibility migration created table {}", tableName);
        } catch (SQLException ex) {
            if (isAlreadyExists(ex)) {
                log.debug("Database compatibility table {} already exists", tableName);
                return;
            }
            log.warn("Database compatibility migration skipped for table {}: {}", tableName, ex.getMessage());
        }
    }

    private void addColumnIfMissing(String sql, String columnName) {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
            log.info("Database compatibility migration added column {}", columnName);
        } catch (SQLException ex) {
            if (isAlreadyExists(ex)) {
                log.debug("Database compatibility column {} already exists", columnName);
                return;
            }
            log.warn("Database compatibility migration skipped for column {}: {}", columnName, ex.getMessage());
        }
    }

    private void createIndexIfMissing(String sql, String indexName) {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
            log.info("Database compatibility migration created index {}", indexName);
        } catch (SQLException ex) {
            if (isAlreadyExists(ex)) {
                log.debug("Database compatibility index {} already exists", indexName);
                return;
            }
            log.warn("Database compatibility migration skipped for index {}: {}", indexName, ex.getMessage());
        }
    }

    private static boolean isAlreadyExists(SQLException ex) {
        String message = ex.getMessage();
        if (message == null) return false;
        String normalized = message.toLowerCase();
        return normalized.contains("duplicate")
                || normalized.contains("already exists")
                || normalized.contains("已存在")
                || normalized.contains("已经存在")
                || normalized.contains("重复");
    }
}
