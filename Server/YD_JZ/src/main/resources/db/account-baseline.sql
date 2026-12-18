-- Empty baseline for a newly registered account; contains no personal data.
CREATE TABLE `account` (
  `id` int NOT NULL AUTO_INCREMENT,
  `money` varchar(20) NOT NULL DEFAULT '0',
  `exempt_money` varchar(20) NOT NULL DEFAULT '0',
  `a_name` varchar(50) NOT NULL,
  `card` varchar(30) DEFAULT NULL,
  `a_disable` tinyint(1) DEFAULT '0',
  `create_time` date DEFAULT NULL,
  `note` varchar(100) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `Account_id_uindex` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=1 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账户表';

CREATE TABLE `action` (
  `id` int NOT NULL AUTO_INCREMENT,
  `h_name` varchar(50) NOT NULL,
  `exempt` tinyint(1) DEFAULT '0',
  `handle` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `action_id_uindex` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=1 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='操作表';

INSERT INTO `action` VALUES (15,'收入',0,0),(16,'支出',0,1),(17,'内部转账',0,2),(18,'借入',1,0),(19,'还钱',1,1),(20,'借出',1,1),(21,'收钱',1,0);

CREATE TABLE `date` (
  `id` int NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `excel` (
  `id` int NOT NULL AUTO_INCREMENT,
  `e_date` date DEFAULT NULL,
  `e_name` varchar(50) NOT NULL,
  `e_path` varchar(255) NOT NULL,
  `condition` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `excel_id_uindex` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `flow` (
  `id` int NOT NULL AUTO_INCREMENT,
  `f_date` date NOT NULL,
  `money` varchar(20) NOT NULL DEFAULT '0',
  `type_id` int NOT NULL,
  `action_id` int NOT NULL,
  `exempt` tinyint(1) NOT NULL DEFAULT '0',
  `note` varchar(100) DEFAULT NULL,
  `f_create_date` date DEFAULT NULL,
  `account_id` int DEFAULT NULL,
  `account_to_id` int DEFAULT NULL,
  `collect` tinyint(1) DEFAULT '0',
  `f_disable` tinyint(1) DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `flow_id_uindex` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=1 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='流水表';

CREATE TABLE `type` (
  `id` int NOT NULL AUTO_INCREMENT,
  `t_name` varchar(50) NOT NULL,
  `parent` int DEFAULT '-1',
  `t_disable` tinyint(1) DEFAULT '0',
  `has_child` tinyint(1) DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `type_id_uindex` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=1 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分类表';

CREATE TABLE `user` (
  `id` int NOT NULL AUTO_INCREMENT,
  `name` varchar(50) NOT NULL,
  `password` int NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `user_id_uindex` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=1 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户表';
