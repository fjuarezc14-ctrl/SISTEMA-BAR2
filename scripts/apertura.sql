-- Ejecutar exclusivamente desde apertura.ps1, con el backend detenido y copia verificada.
BEGIN;
SET LOCAL lock_timeout = '10s';
SET LOCAL search_path = public;
CREATE TABLE taita_apertura_v1 (aplicada timestamptz NOT NULL DEFAULT now());
INSERT INTO taita_apertura_v1 DEFAULT VALUES;
DO $$
BEGIN
  IF NOT EXISTS (SELECT FROM usuarios WHERE activo AND rol = 'ROLE_ADMIN')
     OR NOT EXISTS (SELECT FROM reservation_policies WHERE id = 1) THEN
    RAISE EXCEPTION 'Falta el administrador activo o la configuración de reservas';
  END IF;
END $$;

-- Sin CASCADE ni reinicio de secuencias. Conserva usuarios, cajas, proveedores,
-- datos de cobro y numeración de comprobantes para evitar reutilizar correlativos.
TRUNCATE anulaciones, bar_events, cash_audit_events, compras, detalle_compras,
  detalle_pedidos, detalle_ventas, historial_accesos, issued_tickets, mermas,
  pagos, pedidos, qr_order_payments, reservation_date_blocks, reservation_guests,
  reservation_tables, reservations, table_sessions, ticket_tiers, turnos_caja,
  ventas, waiter_handovers, waiter_shifts, receta_insumos, productos, categorias,
  mesas, reservation_zones;

UPDATE reservation_policies SET open_days='FRIDAY,SATURDAY', opening_time='21:30',
  booking_cutoff_time='12:00', arrival_cutoff_time='23:00', door_tolerance_minutes=30,
  default_grace_minutes=30, payment_hold_minutes=15, refund_deadline_hours=0,
  max_party_size=20, auto_confirm_max_party_size=6,
  default_pricing_notice='Pista sin mínimo. VIP y Box con consumo mínimo por mesa.',
  no_show_policy_text='A las 23:00 se libera la mesa. Los adelantos no se devuelven por cancelación ni inasistencia.'
WHERE id=1;

INSERT INTO reservation_zones(name,icon,description,min_consumption,requires_approval,active,display_order,
    payment_mode,deposit_type,deposit_value,table_price,payment_kind) VALUES
('Pista','🎶','Mesas junto a la pista de baile',0,false,true,1,'NONE','FIXED',0,0,'CONSUMABLE'),
('VIP','⭐','Lounge con vista a la pista',250,true,true,2,'NONE','FIXED',0,0,'CONSUMABLE'),
('Box VIP','✨','Box privado para grupos',500,true,true,3,'NONE','FIXED',0,0,'CONSUMABLE');

-- No ofrecer un adelanto si no hay una cuenta de destino configurada.
UPDATE reservation_zones SET payment_mode='DEPOSIT', deposit_type='PERCENT',
  deposit_value=50, table_price=500
WHERE name='Box VIP' AND (
  EXISTS (SELECT FROM payment_method_settings WHERE reservations_enabled
      AND trim(holder_name)<>'' AND trim(phone_number)<>'')
  OR EXISTS (SELECT FROM reservation_policies WHERE id=1 AND trim(bank_account)<>''
      AND trim(account_holder)<>'' AND trim(bank_name)<>''));

INSERT INTO mesas(numero_mesa,capacidad,capacidad_maxima,zone_name,reservable,estado,qr_token,qr_enabled)
SELECT zona || ' ' || lpad(n::text,2,'0'), plazas, maximo, zona, true, 'LIBRE',
       gen_random_uuid()::text, true
FROM (VALUES ('Pista',12,4,6),('VIP',6,6,8),('Box VIP',4,8,12)) AS z(zona,total,plazas,maximo)
CROSS JOIN LATERAL generate_series(1,total) AS g(n);

-- S/ referenciales. El stock de barra abierta se lleva por dosis de 5 ml,
-- separado de las botellas cerradas para venta. Hielo por porción de 100 g.
CREATE TEMP TABLE carta (
  codigo text PRIMARY KEY, categoria text NOT NULL, nombre text UNIQUE NOT NULL,
  precio numeric NOT NULL, costo numeric, stock integer NOT NULL, minimo integer NOT NULL,
  preparacion boolean DEFAULT false, descripcion text
) ON COMMIT DROP;

INSERT INTO carta(codigo,categoria,nombre,precio,costo,stock,minimo) VALUES
('cer','Cervezas','Pilsen Callao 305 ml',12,3.40,240,48),
('cri','Cervezas','Cristal 305 ml',11,3.10,120,24),
('cus','Cervezas','Cusqueña Dorada 330 ml',14,4.20,120,24),
('neg','Cervezas','Cusqueña Negra 330 ml',15,4.50,48,12),
('cor','Cervezas','Corona Extra 355 ml',16,5.60,144,24),
('hei','Cervezas','Heineken 330 ml',16,5.20,96,24),
('cero','Cervezas','Heineken 0.0 330 ml',14,4.90,24,6),
('red','Whisky','Johnnie Walker Red Label 750 ml',180,62,12,3),
('black','Whisky','Johnnie Walker Black Label 750 ml',320,124,8,2),
('gold','Whisky','Johnnie Walker Gold Label Reserve 750 ml',490,229,4,1),
('jack','Whisky','Jack Daniel’s Old No. 7 750 ml',280,99,6,2),
('chivas','Whisky','Chivas Regal 12 años 750 ml',310,119,6,2),
('cart','Ron','Cartavio Black 750 ml',120,29,12,3),
('bac','Ron','Bacardí Carta Blanca 750 ml',155,48,8,2),
('flor','Ron','Flor de Caña 7 años 750 ml',210,74,6,2),
('zaca','Ron','Zacapa 23 750 ml',480,245,3,1),
('smir','Vodka','Smirnoff Red 750 ml',140,39,10,3),
('abs','Vodka','Absolut Blue 750 ml',190,58,12,3),
('grey','Vodka','Grey Goose 750 ml',360,151,4,1),
('cuervo','Tequila','José Cuervo Especial Reposado 750 ml',220,75,8,2),
('julio','Tequila','Don Julio Blanco 750 ml',440,199,4,1),
('q','Pisco','Santiago Queirolo Quebranta 750 ml',130,35,8,2),
('port','Pisco','Pisco Portón Mosto Verde 750 ml',245,98,5,1),
('gallos','Pisco','Cuatro Gallos Acholado 750 ml',150,45,6,2),
('gin','Gin','Beefeater London Dry 750 ml',210,72,6,2),
('bombay','Gin','Bombay Sapphire 750 ml',260,94,5,1),
('jag','Licores','Jägermeister 700 ml',230,79,6,2),
('baileys','Licores','Baileys Original 750 ml',210,74,4,1),
('esp','Espumantes','Riccadonna Asti 750 ml',165,52,8,2),
('brut','Espumantes','Chandon Extra Brut 750 ml',240,89,6,2),
('cola','Gaseosas y mixers','Coca-Cola 500 ml',8,2.40,120,24),
('zero','Gaseosas y mixers','Coca-Cola Sin Azúcar 500 ml',8,2.40,48,12),
('inca','Gaseosas y mixers','Inca Kola 500 ml',8,2.40,72,12),
('sprite','Gaseosas y mixers','Sprite 500 ml',8,2.30,48,12),
('ginger','Gaseosas y mixers','Evervess Ginger Ale 500 ml',9,2.50,60,12),
('tonic','Gaseosas y mixers','Schweppes Tónica 310 ml',10,3.20,48,12),
('agua','Agua','San Luis sin gas 625 ml',7,1.45,192,36),
('gas','Agua','San Mateo con gas 600 ml',8,1.90,60,12),
('rb','Energizantes','Red Bull 250 ml',18,6.80,96,24),
('rbs','Energizantes','Red Bull Sugarfree 250 ml',18,7,24,6),
('mon','Energizantes','Monster Energy 473 ml',19,8.50,24,6),
('volt','Energizantes','Volt original 300 ml',10,2.30,48,12),
('marl','Cigarros y accesorios','Marlboro Red · cajetilla de 20',32,22,16,4),
('goldc','Cigarros y accesorios','Marlboro Gold · cajetilla de 20',32,22,12,3),
('luck','Cigarros y accesorios','Lucky Strike Original · cajetilla de 20',30,20,12,3),
('bic','Cigarros y accesorios','Encendedor BIC Mini',6,2.50,24,6),
('pisco','Insumos de barra','Pisco quebranta · 5 ml',0,0.24,1200,300),
('ron','Insumos de barra','Ron blanco · 5 ml',0,0.32,900,150),
('osc','Insumos de barra','Ron oscuro · 5 ml',0,0.20,600,150),
('vod','Insumos de barra','Vodka · 5 ml',0,0.26,750,150),
('teq','Insumos de barra','Tequila reposado · 5 ml',0,0.50,600,150),
('wh','Insumos de barra','Whisky Red Label · 5 ml',0,0.41,450,150),
('jd','Insumos de barra','Whisky Jack Daniel’s · 5 ml',0,0.66,300,90),
('gine','Insumos de barra','Gin London Dry · 5 ml',0,0.48,450,150),
('jager','Insumos de barra','Jägermeister · 5 ml',0,0.56,280,56),
('triple','Insumos de barra','Triple sec · 5 ml',0,0.30,300,60),
('aper','Insumos de barra','Aperol · 5 ml',0,0.43,300,60),
('pro','Insumos de barra','Prosecco · 5 ml',0,0.37,450,120),
('lim','Insumos de barra','Zumo de limón · 5 ml',0,0.09,600,120),
('mar','Insumos de barra','Pulpa de maracuyá · 5 ml',0,0.08,300,60),
('jar','Insumos de barra','Jarabe de goma · 5 ml',0,0.05,400,80),
('clar','Insumos de barra','Clara pasteurizada · 5 ml',0,0.12,150,30),
('ang','Insumos de barra','Amargo de Angostura · golpe',0,0.17,180,30),
('hier','Insumos de barra','Hierbabuena · ramita',0,0.15,70,15),
('soda','Insumos de barra','Soda · 5 ml',0,0.03,400,80),
('col','Insumos de barra','Cola de barra · 5 ml',0,0.02,900,200),
('ginmix','Insumos de barra','Ginger ale de barra · 5 ml',0,0.03,1200,240),
('ton','Insumos de barra','Agua tónica de barra · 5 ml',0,0.05,600,120),
('nar','Insumos de barra','Jugo de naranja · 5 ml',0,0.05,500,100),
('gran','Insumos de barra','Granadina · 5 ml',0,0.07,150,40),
('h','Insumos de barra','Hielo · 100 g',0,0.16,900,180),
('sal','Insumos de barra','Sal y limón · porción',0,0.30,65,15),
('r0','Cócteles','Pisco Sour',28,NULL,0,2),
('r1','Cócteles','Maracuyá Sour',30,NULL,0,2),
('r2','Cócteles','Chilcano clásico',24,NULL,0,2),
('r3','Cócteles','Chilcano de maracuyá',26,NULL,0,2),
('r4','Cócteles','Mojito cubano',26,NULL,0,2),
('r5','Cócteles','Mojito de maracuyá',28,NULL,0,2),
('r6','Cócteles','Cuba Libre',22,NULL,0,2),
('r7','Cócteles','Daiquiri clásico',25,NULL,0,2),
('r8','Cócteles','Margarita clásica',30,NULL,0,2),
('r9','Cócteles','Tequila Sunrise',28,NULL,0,2),
('r10','Cócteles','Gin Tonic',30,NULL,0,2),
('r11','Cócteles','Vodka Tonic',25,NULL,0,2),
('r12','Cócteles','Destornillador',23,NULL,0,2),
('r13','Cócteles','Whisky Sour',32,NULL,0,2),
('r14','Cócteles','Aperol Spritz',35,NULL,0,2),
('r15','Shots','Tequila José Cuervo 45 ml',17,NULL,0,2),
('r16','Shots','Jägermeister 45 ml',18,NULL,0,2),
('r17','Shots','Vodka Smirnoff 45 ml',12,NULL,0,2),
('r18','Shots','Jack Daniel’s 45 ml',22,NULL,0,2),
('r19','Shots','Pisco quebranta 45 ml',12,NULL,0,2),
('r20','Baldes','Balde Pilsen × 6',65,NULL,0,2),
('r21','Baldes','Balde Cristal × 6',60,NULL,0,2),
('r22','Baldes','Balde Cusqueña Dorada × 6',76,NULL,0,2),
('r23','Baldes','Balde Corona × 6',88,NULL,0,2),
('r24','Baldes','Balde Heineken × 6',88,NULL,0,2),
('r25','Combos','Red Label + 3 Coca-Cola + hielo',195,NULL,0,2),
('r26','Combos','Black Label + 3 Ginger Ale + hielo',335,NULL,0,2),
('r27','Combos','Cartavio Black + 3 Coca-Cola + hielo',135,NULL,0,2),
('r28','Combos','Absolut + 4 Red Bull + hielo',245,NULL,0,2),
('r29','Combos','Beefeater + 4 tónicas + hielo',235,NULL,0,2),
('r30','Combos','Queirolo + 3 Ginger Ale + hielo',145,NULL,0,2),
('r31','Complementos','Hielera de 1 kg',10,NULL,0,2);

CREATE TEMP TABLE formulas (
  bebida text REFERENCES carta(codigo), insumo text REFERENCES carta(codigo),
  unidades integer NOT NULL CHECK (unidades > 0), PRIMARY KEY (bebida,insumo)
) ON COMMIT DROP;

INSERT INTO formulas VALUES
('r0','pisco',12),('r0','lim',6),('r0','jar',4),('r0','clar',3),('r0','ang',2),('r0','h',1),
('r1','pisco',12),('r1','mar',6),('r1','lim',3),('r1','jar',4),('r1','clar',3),('r1','ang',2),('r1','h',1),
('r2','pisco',12),('r2','lim',3),('r2','ginmix',24),('r2','ang',2),('r2','h',2),
('r3','pisco',12),('r3','mar',6),('r3','lim',2),('r3','ginmix',20),('r3','jar',2),('r3','h',2),
('r4','ron',10),('r4','lim',5),('r4','jar',4),('r4','hier',2),('r4','soda',16),('r4','h',2),
('r5','ron',10),('r5','mar',6),('r5','lim',3),('r5','jar',3),('r5','hier',2),('r5','soda',14),('r5','h',2),
('r6','osc',10),('r6','col',24),('r6','lim',2),('r6','h',2),
('r7','ron',12),('r7','lim',5),('r7','jar',3),('r7','h',1),
('r8','teq',10),('r8','triple',4),('r8','lim',5),('r8','sal',1),('r8','h',1),
('r9','teq',10),('r9','nar',20),('r9','gran',3),('r9','h',2),
('r10','gine',10),('r10','ton',30),('r10','lim',1),('r10','h',2),
('r11','vod',10),('r11','ton',30),('r11','lim',2),('r11','h',2),
('r12','vod',10),('r12','nar',24),('r12','h',2),
('r13','wh',12),('r13','lim',5),('r13','jar',4),('r13','clar',3),('r13','ang',2),('r13','h',1),
('r14','aper',12),('r14','pro',18),('r14','soda',6),('r14','h',2),
('r15','teq',9),('r15','sal',1),
('r16','jager',9),
('r17','vod',9),
('r18','jd',9),
('r19','pisco',9),
('r20','cer',6),('r20','h',5),
('r21','cri',6),('r21','h',5),
('r22','cus',6),('r22','h',5),
('r23','cor',6),('r23','h',5),
('r24','hei',6),('r24','h',5),
('r25','red',1),('r25','cola',3),('r25','h',10),
('r26','black',1),('r26','ginger',3),('r26','h',10),
('r27','cart',1),('r27','cola',3),('r27','h',10),
('r28','abs',1),('r28','rb',4),('r28','h',10),
('r29','gin',1),('r29','tonic',4),('r29','h',10),
('r30','q',1),('r30','ginger',3),('r30','h',10),
('r31','h',10);

UPDATE carta c SET costo=r.total, descripcion=r.detalle, preparacion=true
FROM (
  SELECT f.bebida, sum(f.unidades*i.costo) AS total,
    string_agg(CASE WHEN i.nombre LIKE '% · 5 ml'
      THEN (f.unidades*5)::text || ' ml ' || replace(i.nombre,' · 5 ml','')
      ELSE f.unidades::text || ' × ' || i.nombre END, ', ' ORDER BY i.codigo) AS detalle
  FROM formulas f JOIN carta i ON i.codigo=f.insumo GROUP BY f.bebida
) r WHERE c.codigo=r.bebida;

INSERT INTO categorias(nombre,activo,estacion)
SELECT DISTINCT categoria,categoria <> 'Insumos de barra','BARRA' FROM carta ORDER BY categoria;
INSERT INTO productos(categoria_id,nombre,descripcion,precio_venta,costo_referencial,
    stock_actual,stock_minimo,disponible,solo_insumo,requires_preparation,version)
SELECT c.id,p.nombre,p.descripcion,p.precio,p.costo,p.stock,p.minimo,c.activo,NOT c.activo,p.preparacion,0
FROM carta p JOIN categorias c ON c.nombre=p.categoria ORDER BY p.categoria,p.nombre;

INSERT INTO receta_insumos(producto_id,insumo_id,cantidad)
SELECT p.id,i.id,f.unidades FROM formulas f
JOIN carta b ON b.codigo=f.bebida JOIN productos p ON p.nombre=b.nombre
JOIN carta a ON a.codigo=f.insumo JOIN productos i ON i.nombre=a.nombre;

DO $$
BEGIN
  IF EXISTS (SELECT FROM carta WHERE costo IS NULL OR (precio > 0 AND precio <= costo))
     OR EXISTS (SELECT FROM formulas f JOIN carta i ON i.codigo=f.insumo
                WHERE i.preparacion OR i.stock < f.unidades)
     OR (SELECT count(*) FROM productos) <> (SELECT count(*) FROM carta)
     OR (SELECT count(*) FROM receta_insumos) <> (SELECT count(*) FROM formulas)
     OR (SELECT count(*) FROM mesas WHERE estado='LIBRE') <> 22
     OR EXISTS (SELECT FROM ventas) OR EXISTS (SELECT FROM pedidos) OR EXISTS (SELECT FROM reservations)
  THEN RAISE EXCEPTION 'La validación de apertura falló'; END IF;
END $$;
SELECT count(*) FILTER (WHERE disponible) AS en_carta, count(*) FILTER (WHERE solo_insumo) AS insumos,
       count(*) FILTER (WHERE requires_preparation) AS recetas FROM productos;
SELECT name, min_consumption, payment_mode FROM reservation_zones ORDER BY display_order;
COMMIT;
