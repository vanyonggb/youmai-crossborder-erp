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
@TableName("ai_kb_chunk")
public class AiKbChunk {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long docId;
    private String docTitle;
    private Integer chunkNo;
    private String content;
    private String vectorJson;
    private String platform;
    private String site;
    private Integer isActive;
    private LocalDateTime createTime;
}
