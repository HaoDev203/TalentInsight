package com.njuit.ti.governance.interfaces.dto;

import java.util.List;

/**
 * 一批 T-02 映射建议（`POST /governance/tags/suggest` 响应；tasks 4.3.10）。
 *
 * @param suggestions 本批建议；已落库的建议 id / 置信度也可由 `GET /tags/unmapped` 读回
 * @param reason      仅在模型不可用或解析失败时有值；界面必须显式显示，不得吞掉
 */
public record TagSuggestionBatchVO(List<TagSuggestionVO> suggestions, String reason) {

    public TagSuggestionBatchVO {
        suggestions = List.copyOf(suggestions);
    }
}
