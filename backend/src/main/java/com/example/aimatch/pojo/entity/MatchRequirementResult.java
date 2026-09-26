package com.example.aimatch.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("match_requirement_result")
public class MatchRequirementResult {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String runId;
    public Long requirementId;
    public String category;
    public String importance;
    public Double fitScore;
    public String fitStatus;
    public Integer localWeight;
    public Integer dimensionWeight;
    public Double effectiveWeight;
    public Double contribution;
    public Double confidence;
    public String formulaJson;
    public String evidenceIdsJson;
    public String explanation;
    public String gapDescription;
    public String inferenceStatus;
    public Long inferenceTaskId;
}
