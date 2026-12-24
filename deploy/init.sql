CREATE DATABASE IF NOT EXISTS webcast DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE webcast;

CREATE TABLE IF NOT EXISTS t_user (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  username      VARCHAR(32)  NOT NULL,
  password_hash VARCHAR(100) NOT NULL,              -- BCrypt
  nickname      VARCHAR(32)  NOT NULL,
  avatar_url    VARCHAR(255) NOT NULL DEFAULT '',
  role          TINYINT      NOT NULL DEFAULT 0,    -- 0=观众 1=主播
  diamonds      BIGINT       NOT NULL DEFAULT 9999998, -- 账户余额（钻石）
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS t_room (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  anchor_id    BIGINT       NOT NULL,
  title        VARCHAR(64)  NOT NULL,
  cover_url    VARCHAR(255) NOT NULL DEFAULT '',
  stream_name  VARCHAR(64)  NOT NULL,               -- room_{id}
  push_token   CHAR(32)     NOT NULL,               -- 推流鉴权
  status       TINYINT      NOT NULL DEFAULT 0,     -- 0=已创建 1=直播中 2=已结束
  viewer_count INT          NOT NULL DEFAULT 0,
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  started_at   DATETIME     NULL,
  ended_at     DATETIME     NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_stream_name (stream_name),
  KEY idx_status_created (status, created_at),
  KEY idx_anchor (anchor_id),
  CONSTRAINT fk_room_anchor FOREIGN KEY (anchor_id) REFERENCES t_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS t_danmaku (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  room_id    BIGINT       NOT NULL,
  user_id    BIGINT       NOT NULL,
  nickname   VARCHAR(32)  NOT NULL,                 -- 发送时昵称快照
  role       TINYINT      NOT NULL DEFAULT 0,       -- 发送时身份：0=观众 1=主播（按房间判断）
  content    VARCHAR(100) NOT NULL,
  created_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_room_id (room_id, id),
  CONSTRAINT fk_danmaku_room FOREIGN KEY (room_id) REFERENCES t_room(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS t_follow (
  id           BIGINT   NOT NULL AUTO_INCREMENT,
  follower_id  BIGINT   NOT NULL,                   -- 关注者
  followee_id  BIGINT   NOT NULL,                   -- 被关注者
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_follower_followee (follower_id, followee_id),
  KEY idx_followee (followee_id),
  CONSTRAINT fk_follow_follower FOREIGN KEY (follower_id) REFERENCES t_user(id),
  CONSTRAINT fk_follow_followee FOREIGN KEY (followee_id) REFERENCES t_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS t_gift_record (
  id              BIGINT      NOT NULL AUTO_INCREMENT,
  room_id         BIGINT      NOT NULL,
  sender_id       BIGINT      NOT NULL,
  sender_nickname VARCHAR(32) NOT NULL,
  gift_id         VARCHAR(32) NOT NULL,
  gift_name       VARCHAR(32) NOT NULL,
  gift_icon       VARCHAR(16) NOT NULL,
  price           INT         NOT NULL,             -- 单价（钻石）
  count           INT         NOT NULL DEFAULT 1,
  created_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_room (room_id, id),
  KEY idx_sender (sender_id),
  CONSTRAINT fk_gift_room FOREIGN KEY (room_id) REFERENCES t_room(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
