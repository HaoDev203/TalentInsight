package com.njuit.ti.collection.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.collection.domain.ImportRowResult;
import com.njuit.ti.collection.domain.repository.ImportRowResultRepository;
import com.njuit.ti.collection.infra.mapper.ImpRowResultMapper;
import com.njuit.ti.collection.infra.po.ImpRowResultPO;
import com.njuit.ti.common.enums.RowResult;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * {@link ImportRowResultRepository} 的 MySQL 实现（tasks 5.1.1）。
 *
 * <p>逐行结果是**追加型**数据：一次导入的几万行在受理时批量写入，之后只读不改。
 * 因此没有 update 路径，{@code saveAll} 直接 batch insert。
 */
@Profile("!test")
@Repository
public class ImportRowResultRepositoryImpl implements ImportRowResultRepository {

    private final ImpRowResultMapper rows;

    public ImportRowResultRepositoryImpl(ImpRowResultMapper rows) {
        this.rows = rows;
    }

    @Override
    public void saveAll(List<ImportRowResult> results) {
        for (ImportRowResult result : results) {
            rows.insert(toPo(result));
        }
    }

    @Override
    public List<ImportRowResult> findByTask(long taskId) {
        return rows.selectList(Wrappers.<ImpRowResultPO>query()
                        .eq("task_id", taskId).orderByAsc("row_no"))
                .stream().map(ImportRowResultRepositoryImpl::toDomain).toList();
    }

    private static ImportRowResult toDomain(ImpRowResultPO po) {
        RowResult result = RowResult.of(po.result)
                .orElseThrow(() -> new IllegalStateException("imp_row_result.result 非法：" + po.result));
        return new ImportRowResult(po.id, po.taskId, po.rowNo, result,
                po.errorCode, po.errorField, po.errorMessage, po.postId,
                po.tagNames, po.tagError);
    }

    private static ImpRowResultPO toPo(ImportRowResult row) {
        ImpRowResultPO po = new ImpRowResultPO();
        po.id = row.id();
        po.taskId = row.taskId();
        po.rowNo = row.rowNo();
        po.result = row.result().code();
        po.errorCode = row.errorCode();
        po.errorField = row.errorField();
        po.errorMessage = row.errorMessage();
        po.postId = row.postId();
        po.tagNames = row.tagNames();
        po.tagError = row.tagError();
        return po;
    }
}
