package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.TaskType;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.storage.FileStorage;
import com.njuit.ti.common.web.ErrorCode;
import org.springframework.stereotype.Service;

/**
 * 导入受理（tasks 4.2.2 的编排；SCN-01、REQ-01/02、plan 5.1 六步的第 0 步）。
 *
 * <p>只做两件事，顺序不可调换：**先落盘、后建任务**。
 *
 * <p><b>为什么顺序不可调换</b>：plan 5.1 的受理是异步的，请求返回后 Servlet 上传流即被容器关闭；
 * 若先建任务再落盘，中途失败会留下一条指向不存在文件的 {@code imp_task}——
 * 它会在前端表现成「任务一直在待校验」，而排障时看到的状态一切正常。
 * 反过来（先落盘、后建任务）失败最多留一个孤儿文件，代价可回收且可发现。
 *
 * <p><b>本类不解析文件</b>：模板结构校验（{@code RowValidator}）与写入（{@code PostPersistService}）
 * 属后续步骤，由任务状态机推进时触发。在此处解析会把一万条的同步耗时塞回 HTTP 请求里，
 * 正是 plan 5.1 要避开的 60s 网关超时。
 *
 * <p>对应 tasks 4.2.2。
 */
@Service
public final class ImportUploadService {

    private final FileStorage storage;
    private final ImportTaskService tasks;

    public ImportUploadService(FileStorage storage, ImportTaskService tasks) {
        this.storage = requireArg(storage, "文件存储端口不能为空");
        this.tasks = requireArg(tasks, "导入任务服务不能为空");
    }

    /**
     * 受理一份上传文件。
     *
     * @param fileName 原始文件名（落 {@code imp_task.file_name}，供用户核对是哪一次上传）
     * @param content  文件字节
     * @throws BusinessException {@code PARAM_INVALID}：文件名为空、内容为空、渠道未知
     */
    public ImportTask accept(String fileName, byte[] content, SourceChannel channel, long createdBy) {
        if (fileName == null || fileName.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "上传文件缺少文件名");
        }
        if (content == null || content.length == 0) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "上传文件内容为空");
        }
        TaskType taskType = taskTypeOf(channel);
        String storagePath = storage.store(fileName.trim(), content);
        // totalRows 传 null：解析前未知。传 0 会让「解析出 0 行」与「还没解析」不可区分
        return tasks.create(new ImportTaskService.NewImportTask(
                taskType, channel, fileName.trim(), storagePath, null, createdBy));
    }

    /**
     * 渠道 → 任务类型。
     *
     * <p>只有「模板导入 / 接口接入」两类走本入口（{@code CK-40} 的三值里「手工补录」是单条补录，
     * 不经文件）。渠道落「行业资料 / 统计公开数据 / 采购人提供资料」时按模板导入处理：
     * 那些是**采集渠道**，与「怎么进来的」正交，用文件导入进来就是模板导入。
     */
    private static TaskType taskTypeOf(SourceChannel channel) {
        if (channel == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "来源渠道不能为空");
        }
        return channel == SourceChannel.API_INTEGRATION ? TaskType.API_INTEGRATION : TaskType.TEMPLATE_IMPORT;
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }
}
