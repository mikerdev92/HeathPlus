-- Country / province / city on every stored address. Street stays in address; these three are the picker values.
ALTER TABLE shops ADD country NVARCHAR2(80) DEFAULT 'China' NOT NULL;
ALTER TABLE shops ADD province NVARCHAR2(80);
ALTER TABLE shops ADD city NVARCHAR2(80);

ALTER TABLE orders ADD country NVARCHAR2(80) DEFAULT 'China' NOT NULL;
ALTER TABLE orders ADD province NVARCHAR2(80);
ALTER TABLE orders ADD city NVARCHAR2(80);

ALTER TABLE buyer_addresses ADD country NVARCHAR2(80) DEFAULT 'China' NOT NULL;
ALTER TABLE buyer_addresses ADD province NVARCHAR2(80);
ALTER TABLE buyer_addresses ADD city NVARCHAR2(80);

CREATE INDEX ix_shops_geo ON shops (country, province, city);
CREATE INDEX ix_orders_geo ON orders (country, province, city);
CREATE INDEX ix_buyer_addresses_geo ON buyer_addresses (country, province, city);

-- Best-effort backfill from the street line (China city names used by the seeder).
UPDATE shops SET province = 'Beijing', city = 'Beijing' WHERE city IS NULL AND LOWER(address) LIKE '%beijing%';
UPDATE shops SET province = 'Shanghai', city = 'Shanghai' WHERE city IS NULL AND LOWER(address) LIKE '%shanghai%';
UPDATE shops SET province = 'Zhejiang', city = 'Hangzhou' WHERE city IS NULL AND LOWER(address) LIKE '%hangzhou%';
UPDATE shops SET province = 'Guangdong', city = 'Guangzhou' WHERE city IS NULL AND LOWER(address) LIKE '%guangzhou%';
UPDATE shops SET province = 'Guangdong', city = 'Shenzhen' WHERE city IS NULL AND LOWER(address) LIKE '%shenzhen%';
UPDATE shops SET province = 'Sichuan', city = 'Chengdu' WHERE city IS NULL AND LOWER(address) LIKE '%chengdu%';
UPDATE shops SET province = 'Chongqing', city = 'Chongqing' WHERE city IS NULL AND LOWER(address) LIKE '%chongqing%';
UPDATE shops SET province = 'Hubei', city = 'Wuhan' WHERE city IS NULL AND LOWER(address) LIKE '%wuhan%';
UPDATE shops SET province = 'Jiangsu', city = 'Nanjing' WHERE city IS NULL AND LOWER(address) LIKE '%nanjing%';
UPDATE shops SET province = 'Guangdong', city = 'Dongguan' WHERE city IS NULL AND LOWER(address) LIKE '%dongguan%';

UPDATE orders SET province = 'Beijing', city = 'Beijing' WHERE city IS NULL AND LOWER(address) LIKE '%beijing%';
UPDATE orders SET province = 'Shanghai', city = 'Shanghai' WHERE city IS NULL AND LOWER(address) LIKE '%shanghai%';
UPDATE orders SET province = 'Zhejiang', city = 'Hangzhou' WHERE city IS NULL AND LOWER(address) LIKE '%hangzhou%';
UPDATE orders SET province = 'Guangdong', city = 'Guangzhou' WHERE city IS NULL AND LOWER(address) LIKE '%guangzhou%';
UPDATE orders SET province = 'Guangdong', city = 'Shenzhen' WHERE city IS NULL AND LOWER(address) LIKE '%shenzhen%';
UPDATE orders SET province = 'Sichuan', city = 'Chengdu' WHERE city IS NULL AND LOWER(address) LIKE '%chengdu%';
UPDATE orders SET province = 'Chongqing', city = 'Chongqing' WHERE city IS NULL AND LOWER(address) LIKE '%chongqing%';
UPDATE orders SET province = 'Hubei', city = 'Wuhan' WHERE city IS NULL AND LOWER(address) LIKE '%wuhan%';
UPDATE orders SET province = 'Jiangsu', city = 'Nanjing' WHERE city IS NULL AND LOWER(address) LIKE '%nanjing%';
UPDATE orders SET province = 'Guangdong', city = 'Dongguan' WHERE city IS NULL AND LOWER(address) LIKE '%dongguan%';

UPDATE buyer_addresses SET province = 'Beijing', city = 'Beijing' WHERE city IS NULL AND LOWER(address) LIKE '%beijing%';
UPDATE buyer_addresses SET province = 'Shanghai', city = 'Shanghai' WHERE city IS NULL AND LOWER(address) LIKE '%shanghai%';
UPDATE buyer_addresses SET province = 'Zhejiang', city = 'Hangzhou' WHERE city IS NULL AND LOWER(address) LIKE '%hangzhou%';
UPDATE buyer_addresses SET province = 'Guangdong', city = 'Guangzhou' WHERE city IS NULL AND LOWER(address) LIKE '%guangzhou%';
UPDATE buyer_addresses SET province = 'Guangdong', city = 'Shenzhen' WHERE city IS NULL AND LOWER(address) LIKE '%shenzhen%';
UPDATE buyer_addresses SET province = 'Sichuan', city = 'Chengdu' WHERE city IS NULL AND LOWER(address) LIKE '%chengdu%';
UPDATE buyer_addresses SET province = 'Chongqing', city = 'Chongqing' WHERE city IS NULL AND LOWER(address) LIKE '%chongqing%';
UPDATE buyer_addresses SET province = 'Hubei', city = 'Wuhan' WHERE city IS NULL AND LOWER(address) LIKE '%wuhan%';
UPDATE buyer_addresses SET province = 'Jiangsu', city = 'Nanjing' WHERE city IS NULL AND LOWER(address) LIKE '%nanjing%';
UPDATE buyer_addresses SET province = 'Guangdong', city = 'Dongguan' WHERE city IS NULL AND LOWER(address) LIKE '%dongguan%';
