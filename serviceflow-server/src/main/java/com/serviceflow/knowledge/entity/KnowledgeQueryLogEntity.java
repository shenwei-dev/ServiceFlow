package com.serviceflow.knowledge.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("sf_knowledge_query_log")
public class KnowledgeQueryLogEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String queryNo;
    private Long userId;
    private String username;
    private String question;
    private String mode;
    private String answer;
    private Integer citationCount;
    private BigDecimal topScore;
    private Boolean refused;
    private Integer latencyMs;
    private String documentIdsJson;
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getQueryNo() { return queryNo; }
    public void setQueryNo(String queryNo) { this.queryNo = queryNo; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getQuestion() { return question; }
    public void setQuestion(String question) { this.question = question; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getAnswer() { return answer; }
    public void setAnswer(String answer) { this.answer = answer; }
    public Integer getCitationCount() { return citationCount; }
    public void setCitationCount(Integer citationCount) { this.citationCount = citationCount; }
    public BigDecimal getTopScore() { return topScore; }
    public void setTopScore(BigDecimal topScore) { this.topScore = topScore; }
    public Boolean getRefused() { return refused; }
    public void setRefused(Boolean refused) { this.refused = refused; }
    public Integer getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Integer latencyMs) { this.latencyMs = latencyMs; }
    public String getDocumentIdsJson() { return documentIdsJson; }
    public void setDocumentIdsJson(String documentIdsJson) { this.documentIdsJson = documentIdsJson; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}