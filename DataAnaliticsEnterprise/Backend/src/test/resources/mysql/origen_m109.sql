-- Origen MySQL sintético de M1-09. tic_mysql_reader solo ve las tablas concedidas.
CREATE DATABASE ventas_m109 CHARACTER SET utf8mb4;
CREATE DATABASE otra_m109 CHARACTER SET utf8mb4;
CREATE TABLE otra_m109.secreta (id INT PRIMARY KEY) ENGINE=InnoDB;
CREATE TABLE ventas_m109.clientes (
    id INT PRIMARY KEY,
    email VARCHAR(120) NOT NULL,
    activo TINYINT(1) NOT NULL DEFAULT 1,
    creado DATETIME NOT NULL,
    saldo DECIMAL(12,2) NULL,
    perfil JSON NULL,
    CONSTRAINT clientes_email_uniq UNIQUE (email)
) ENGINE=InnoDB;
CREATE TABLE ventas_m109.pedidos (
    id BIGINT UNSIGNED PRIMARY KEY,
    cliente_id INT NOT NULL,
    estado ENUM('nuevo','pagado') NOT NULL,
    total DECIMAL(12,2) NOT NULL,
    CONSTRAINT pedidos_cliente_fk FOREIGN KEY (cliente_id) REFERENCES ventas_m109.clientes(id)
) ENGINE=InnoDB;
CREATE TABLE ventas_m109.lineas (
    pedido_id BIGINT UNSIGNED NOT NULL,
    linea SMALLINT NOT NULL,
    producto VARCHAR(80) NOT NULL,
    PRIMARY KEY (pedido_id, linea),
    CONSTRAINT lineas_pedido_fk FOREIGN KEY (pedido_id) REFERENCES ventas_m109.pedidos(id)
) ENGINE=InnoDB;
CREATE TABLE ventas_m109.externos (
    id INT PRIMARY KEY,
    secreta_id INT NOT NULL,
    CONSTRAINT externos_secreta_fk FOREIGN KEY (secreta_id) REFERENCES otra_m109.secreta(id)
) ENGINE=InnoDB;
CREATE TABLE ventas_m109.oculta (id INT PRIMARY KEY, nota VARCHAR(40)) ENGINE=InnoDB;
CREATE VIEW ventas_m109.resumen AS SELECT id, email FROM ventas_m109.clientes;
INSERT INTO otra_m109.secreta VALUES (1);
INSERT INTO ventas_m109.clientes VALUES (1,'valor-sensible-m109@example.test',1,'2026-01-01 10:00:00',10.50,'{"segmento":"oro"}');
INSERT INTO ventas_m109.pedidos VALUES (1,1,'pagado',99.90);
INSERT INTO ventas_m109.lineas VALUES (1,1,'producto-sensible-m109');
INSERT INTO ventas_m109.externos VALUES (1,1);
INSERT INTO ventas_m109.oculta VALUES (1,'nota-oculta');
GRANT SELECT ON ventas_m109.clientes TO 'tic_mysql_reader'@'%';
GRANT SELECT ON ventas_m109.pedidos TO 'tic_mysql_reader'@'%';
GRANT SELECT ON ventas_m109.lineas TO 'tic_mysql_reader'@'%';
GRANT SELECT ON ventas_m109.externos TO 'tic_mysql_reader'@'%';
GRANT SELECT ON ventas_m109.resumen TO 'tic_mysql_reader'@'%';
