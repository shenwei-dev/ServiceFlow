package com.serviceflow.report;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serviceflow.auth.AuthenticatedUser;
import com.serviceflow.auth.DataScopeResolver;
import com.serviceflow.shared.exception.ErrorCode;
import com.serviceflow.shared.exception.ServiceFlowException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;





@Service
public class ReportService {

    private static final int LOW_STOCK_THRESHOLD = 5;
    private static final int MAX_DAYS = 365;

    private final JdbcTemplate jdbcTemplate;
    private final DataScopeResolver dataScope;
    private final ObjectMapper objectMapper;

    public ReportService(JdbcTemplate jdbcTemplate, DataScopeResolver dataScope, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.dataScope = dataScope;
        this.objectMapper = objectMapper;
    }

    public ReportDtos.DashboardResponse dashboard(int days) {
        if (days < 1 || days > MAX_DAYS) {
            throw new ServiceFlowException(ErrorCode.VALIDATION_FAILED,
                    "days 需在 1 到 " + MAX_DAYS + " 之间");
        }
        Scope scope = scope();
        Instant generatedAt = Instant.now();
        if (scope.empty()) {
            return emptyDashboard(generatedAt, days);
        }
        List<Object> params = new ArrayList<>();
        String where = where(scope, "w", params);

        long total = count("SELECT COUNT(*) FROM sf_work_order w" + where, params);
        long closed = count("SELECT COUNT(*) FROM sf_work_order w" + where
                + " AND w.status IN ('CLOSED', 'CANCELLED')", params);
        long openExceptions = count("SELECT COUNT(*) FROM sf_exception_case e"
                + " JOIN sf_work_order w ON w.id = e.work_order_id" + where
                + " AND e.status IN ('OPEN', 'ACKNOWLEDGED')", params);
        long slaBreached = count("SELECT COUNT(*) FROM sf_sla_instance s"
                + " JOIN sf_work_order w ON w.id = s.work_order_id" + where
                + " AND (s.response_status = 'BREACHED' OR s.resolution_status = 'BREACHED')", params);

        List<ReportDtos.NameCount> byStatus = group(
                "SELECT w.status, COUNT(*) FROM sf_work_order w" + where
                        + " GROUP BY w.status ORDER BY COUNT(*) DESC", params);
        List<ReportDtos.NameCount> byPriority = group(
                "SELECT w.priority, COUNT(*) FROM sf_work_order w" + where
                        + " GROUP BY w.priority ORDER BY COUNT(*) DESC", params);
        List<ReportDtos.NameCount> byRegion = group(
                "SELECT w.region_code, COUNT(*) FROM sf_work_order w" + where
                        + " GROUP BY w.region_code ORDER BY COUNT(*) DESC", params);
        List<ReportDtos.NameCount> exceptionsByType = group(
                "SELECT e.exception_type, COUNT(*) FROM sf_exception_case e"
                        + " JOIN sf_work_order w ON w.id = e.work_order_id" + where
                        + " GROUP BY e.exception_type ORDER BY COUNT(*) DESC", params);
        List<ReportDtos.NameCount> exceptionsByStatus = group(
                "SELECT e.status, COUNT(*) FROM sf_exception_case e"
                        + " JOIN sf_work_order w ON w.id = e.work_order_id" + where
                        + " GROUP BY e.status ORDER BY COUNT(*) DESC", params);
        List<ReportDtos.NameCount> slaResponse = group(
                "SELECT s.response_status, COUNT(*) FROM sf_sla_instance s"
                        + " JOIN sf_work_order w ON w.id = s.work_order_id" + where
                        + " GROUP BY s.response_status ORDER BY COUNT(*) DESC", params);
        List<ReportDtos.NameCount> slaResolution = group(
                "SELECT s.resolution_status, COUNT(*) FROM sf_sla_instance s"
                        + " JOIN sf_work_order w ON w.id = s.work_order_id" + where
                        + " GROUP BY s.resolution_status ORDER BY COUNT(*) DESC", params);

        List<Object> trendParams = new ArrayList<>(params);
        trendParams.add(LocalDate.now(ZoneOffset.UTC).minusDays(days - 1L).atStartOfDay());
        List<ReportDtos.TrendPoint> dailyCreated = dailyCreated(
                "SELECT CAST(w.created_at AS DATE), COUNT(*) FROM sf_work_order w" + where
                        + " AND w.created_at >= ? GROUP BY CAST(w.created_at AS DATE) ORDER BY CAST(w.created_at AS DATE)",
                trendParams, days);
        long inventoryWarnings = count(
                "SELECT COUNT(*) FROM sf_inventory WHERE on_hand_stock - reserved_stock <= ?",
                List.of(LOW_STOCK_THRESHOLD));

        return new ReportDtos.DashboardResponse(
                generatedAt, days, total, total - closed, closed,
                openExceptions, slaBreached, inventoryWarnings,
                byStatus, byPriority, byRegion, exceptionsByType, exceptionsByStatus,
                slaResponse, slaResolution, dailyCreated);
    }

    public ReportDtos.AiQualityResponse aiQuality() {
        List<ReportDtos.AiAnalysisStat> analyses = jdbcTemplate.query(
                "SELECT analysis_type, COUNT(*),"
                        + " SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END),"
                        + " SUM(CASE WHEN status = 'FALLBACK' THEN 1 ELSE 0 END),"
                        + " SUM(CASE WHEN status = 'ERROR' THEN 1 ELSE 0 END)"
                        + " FROM sf_ai_analysis GROUP BY analysis_type ORDER BY analysis_type",
                (rs, rowNum) -> new ReportDtos.AiAnalysisStat(
                        rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)));

        long documents = count("SELECT COUNT(*) FROM sf_knowledge_document", List.of());
        long indexed = count("SELECT COUNT(*) FROM sf_knowledge_document WHERE status = 'INDEXED'", List.of());
        long queries = count("SELECT COUNT(*) FROM sf_knowledge_query_log", List.of());
        long refused = count("SELECT COUNT(*) FROM sf_knowledge_query_log WHERE refused = TRUE", List.of());

        List<ReportDtos.EvalSummary> latest = jdbcTemplate.query(
                "SELECT r.run_no, r.dataset_key, r.suite_type, r.status, r.passed_cases,"
                        + " r.total_cases, r.metrics_json, r.completed_at"
                        + " FROM sf_eval_run r WHERE r.id = ("
                        + "   SELECT MAX(x.id) FROM sf_eval_run x WHERE x.dataset_key = r.dataset_key"
                        + " ) ORDER BY r.dataset_key",
                (rs, rowNum) -> {
                    JsonNode metrics = readJson(rs.getString(7));
                    return new ReportDtos.EvalSummary(
                            rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getInt(5), rs.getInt(6), metrics.path("passRate").asDouble(0),
                            metrics, instant(rs.getTimestamp(8)));
                });

        return new ReportDtos.AiQualityResponse(
                Instant.now(), analyses, documents, indexed, queries, refused, latest);
    }

    private Scope scope() {
        AuthenticatedUser user = dataScope.current();
        List<String> regions = user.allRegions() ? null : user.regions();
        List<Long> engineerIds = null;
        if (user.isEngineer()) {
            engineerIds = jdbcTemplate.queryForList(
                    "SELECT id FROM sf_engineer WHERE user_id = ?", Long.class, user.userId());
        }
        boolean empty = (regions != null && regions.isEmpty())
                || (engineerIds != null && engineerIds.isEmpty());
        return new Scope(regions, engineerIds, empty);
    }

    private String where(Scope scope, String alias, List<Object> params) {
        StringBuilder sql = new StringBuilder(" WHERE 1 = 1");
        if (scope.regions() != null) {
            if (!scope.regions().isEmpty()) {
                sql.append(" AND ").append(alias).append(".region_code IN (")
                        .append(placeholders(scope.regions().size())).append(")");
                params.addAll(scope.regions());
            }
        }
        if (scope.engineerIds() != null) {
            if (!scope.engineerIds().isEmpty()) {
                sql.append(" AND ").append(alias).append(".current_engineer_id IN (")
                        .append(placeholders(scope.engineerIds().size())).append(")");
                params.addAll(scope.engineerIds());
            }
        }
        return sql.toString();
    }

    private long count(String sql, List<Object> params) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, params.toArray());
        return value == null ? 0L : value;
    }

    private List<ReportDtos.NameCount> group(String sql, List<Object> params) {
        return jdbcTemplate.query(sql, (rs, rowNum) ->
                new ReportDtos.NameCount(rs.getString(1), rs.getLong(2)), params.toArray());
    }

    private List<ReportDtos.TrendPoint> dailyCreated(String sql, List<Object> params, int days) {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbcTemplate.query(sql, rs -> {
            counts.put(rs.getDate(1).toLocalDate().toString(), rs.getLong(2));
        }, params.toArray());

        List<ReportDtos.TrendPoint> points = new ArrayList<>();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE;
        for (int i = days - 1; i >= 0; i--) {
            String date = today.minusDays(i).format(formatter);
            points.add(new ReportDtos.TrendPoint(date, counts.getOrDefault(date, 0L)));
        }
        return points;
    }

    private ReportDtos.DashboardResponse emptyDashboard(Instant generatedAt, int days) {
        List<ReportDtos.TrendPoint> points = new ArrayList<>();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        for (int i = days - 1; i >= 0; i--) {
            points.add(new ReportDtos.TrendPoint(today.minusDays(i).toString(), 0));
        }
        return new ReportDtos.DashboardResponse(
                generatedAt, days, 0, 0, 0, 0, 0, 0,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), points);
    }

    private JsonNode readJson(String json) {
        if (json == null || json.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private String placeholders(int size) {
        return String.join(",", Collections.nCopies(size, "?"));
    }

    private record Scope(List<String> regions, List<Long> engineerIds, boolean empty) {
    }
}