package com.njuit.ti.system.interfaces.dto;

import java.util.List;

/** 账号分页（{@code {list, total}}，plan 6.1「分页」行；tasks 4.7.2）。 */
public record UserPageVO(List<UserVO> list, long total) {

    public UserPageVO {
        list = List.copyOf(list);
    }
}
