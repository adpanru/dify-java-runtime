package com.dify.dto;

import com.dify.model.Account;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Account DTO
 * 用于API响应的Account数据传输对象
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AccountDTO {

    @JsonProperty("id")
    private String id;

    @JsonProperty("name")
    private String name;

    @JsonProperty("email")
    private String email;

    public static AccountDTO fromEntity(Account account) {
        if (account == null) {
            return null;
        }
        return new AccountDTO(
            account.getId().toString(),
            account.getName(),
            account.getEmail()
        );
    }
}
