package com.youmai.erp.ai.entity;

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
@TableName("ai_chat_session")
public class AiChatSession {
    @TableId
    private String id;
    private Long tenantId;
    private Long userId;
    private String title;
    private String platform;
    private String site;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
