package com.aliyun.autowonder.workitem.dto;

import com.fasterxml.jackson.annotation.JsonGetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ParticipantVO {
    private Long userId;
    private String targetType;
    private String name;
    private String displayId;
    private String role;
    private String roleName;
    /** 数字人类型：STANDARD=标准数字人、PLATFORM=平台数字人（Chief）；人类为 null。 */
    private String agentKind;
    private boolean isAgent;
    private boolean online;
    private String status;
    private String executorStatus;
    private String squadName;
    private boolean currentSquad;
    @JsonIgnore
    private String username;
    @JsonIgnore
    private String email;

    @JsonGetter("isAgent")
    public boolean isAgent() {
        return isAgent;
    }

    @JsonSetter("isAgent")
    public void setAgent(boolean agent) {
        isAgent = agent;
    }
}
