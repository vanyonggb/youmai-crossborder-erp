package com.youmai.erp.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("ai_kb_document")
public class AiKbDocument {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private String docCode;
    private String title;
    private String docType;
    private String platform;
    private String site;
    private String version;
    private Integer isActive;
    private String fileUrl;
    private String content;
    private Integer chunkCount;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
