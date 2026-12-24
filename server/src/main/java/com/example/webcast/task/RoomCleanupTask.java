package com.example.webcast.task;

import com.example.webcast.config.AppProperties;
import com.example.webcast.service.RoomService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.HashSet;
import java.util.Set;

/**
 * 房间定时清理与对账任务：每分钟执行一次，作为「回调丢失 / 异常退出」情况下的兜底机制。
 * 1) 关闭创建超过 30 分钟仍未开播的 CREATED 空房间；
 * 2) 对比 SRS 当前实际活跃推流列表，把数据库标记为 LIVE 但 SRS 已无流（且非刚开播 30s 内）的房间关闭。
 */
@Component
public class RoomCleanupTask {

    private static final Logger log = LoggerFactory.getLogger(RoomCleanupTask.class);

    private final RoomService roomService;
    private final AppProperties props;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public RoomCleanupTask(RoomService roomService, AppProperties props, ObjectMapper objectMapper) {
        this.roomService = roomService;
        this.props = props;
        this.objectMapper = objectMapper;
        this.restClient = RestClient.builder().build();
    }

    /** fixedDelay=60s：上一轮执行结束后间隔 60 秒再执行下一轮；启动 30 秒后开始首次执行。 */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void run() {
        try {
            roomService.closeStaleCreatedRooms();
        } catch (Exception e) {
            log.warn("Cleanup stale created rooms failed: {}", e.getMessage());
        }
        try {
            Set<String> active = fetchActiveStreams();
            roomService.closeOfflineLiveRooms(active);
        } catch (Exception e) {
            // SRS unreachable: skip reconciliation, keep current state
            log.debug("Skip live room reconcile: {}", e.getMessage());
        }
    }

    private Set<String> fetchActiveStreams() throws Exception {
        String body = restClient.get()
                .uri(props.getSrsApi() + "/api/v1/streams")
                .retrieve()
                .body(String.class);
        Set<String> names = new HashSet<>();
        if (body == null) {
            return names;
        }
        JsonNode root = objectMapper.readTree(body);
        for (JsonNode s : root.path("streams")) {
            String name = s.path("name").asText();
            if (name != null && !name.isEmpty()) {
                names.add(name);
            }
        }
        return names;
    }
}
