"""
Idempotent local demo data seeder for ALOP Cloud (alop-local-e2e).
Populates realistic business records across all active MySQL schemas and
indexes published listings into Elasticsearch (alop_listing_read) so every
admin console (5173) and user portal (5174) screen renders rich live data.

All IDs use deterministic 980xxx / 990xxx demo ranges with INSERT IGNORE.
Never modifies spec/alop-v7.0/ and contains zero real secrets or PII.
"""

from __future__ import annotations

import datetime
import hashlib
import hmac
import json
import os
from pathlib import Path
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request

ROOT = Path(__file__).resolve().parent.parent
MYSQL_CONTAINER = "alop-local-e2e-mysql-1"
MYSQL_USER = "root"
MYSQL_PASS = "root123456"
ES_URL = "http://127.0.0.1:49200"
ES_INDEX = "alop_listing_read"
RUSTFS_ENDPOINT = os.environ.get("ALOP_LOCAL_RUSTFS_ENDPOINT", "http://127.0.0.1:49000")
RUSTFS_ACCESS_KEY = os.environ.get("ALOP_LOCAL_RUSTFS_ACCESS_KEY", "rustfsadmin")
RUSTFS_SECRET_KEY = os.environ.get("ALOP_LOCAL_RUSTFS_SECRET_KEY", "rustfsadmin123")
RUSTFS_PUBLIC_BUCKET = "alop-listings-public"

DEMO_SQL = r"""
SET NAMES utf8mb4;

-- =====================================================================
-- 0. alop_iam: 6-role demo account matrix (all share DemoPass#2026)
-- =====================================================================
USE alop_iam;

SET @DEMO_PWD_HASH = (SELECT password_hash FROM platform_user WHERE id = 1001 LIMIT 1);

INSERT IGNORE INTO platform_user (id, username, password_hash, status) VALUES
  (1002, 'cashier',     @DEMO_PWD_HASH, 'ACTIVE'),
  (1003, 'auditor',     @DEMO_PWD_HASH, 'ACTIVE'),
  (1004, 'manager',     @DEMO_PWD_HASH, 'ACTIVE'),
  (1005, 'technician',  @DEMO_PWD_HASH, 'ACTIVE'),
  (1006, 'tenant_user', @DEMO_PWD_HASH, 'ACTIVE');

INSERT IGNORE INTO role (id, tenant_id, role_code, role_name, status, risk_level) VALUES
  (3011, 100, 'FINANCE_CASHIER',     '财务出纳',   'ACTIVE', 2),
  (3012, 100, 'FINANCE_AUDITOR',     '财务复核员', 'ACTIVE', 3),
  (3013, 100, 'ASSET_MANAGER',       '资产管家',   'ACTIVE', 2),
  (3014, 100, 'EXTERNAL_TECHNICIAN', '外部维修师傅', 'ACTIVE', 1),
  (3015, 100, 'TENANT_CUSTOMER',     '普通租客',   'ACTIVE', 1);

INSERT IGNORE INTO role_permission (role_id, permission_id) VALUES
  -- FINANCE_CASHIER: billing, reconciliation, invoice, asset view
  (3011, 4001), (3011, 4007), (3011, 4015), (3011, 4050), (3011, 4053),
  -- FINANCE_AUDITOR: dual-approval / refund / settlement / reconciliation / AP / invoice
  (3012, 4001), (3012, 4003), (3012, 4015), (3012, 4016), (3012, 4019), (3012, 4020), (3012, 4023), (3012, 4024), (3012, 4050), (3012, 4051),
  -- ASSET_MANAGER: asset, CRM, reservation, agreement full flow
  (3013, 4001), (3013, 4002), (3013, 4003), (3013, 4004), (3013, 4005), (3013, 4006),
  (3013, 4012), (3013, 4013), (3013, 4014),
  (3013, 4041), (3013, 4042), (3013, 4043), (3013, 4044), (3013, 4045),
  -- EXTERNAL_TECHNICIAN: view & edit assigned work orders
  (3014, 4001), (3014, 4002),
  -- TENANT_CUSTOMER: read-only
  (3015, 4001);

INSERT IGNORE INTO permission (id, permission_code, permission_name, module_code) VALUES
  (4015, 'reconciliation:handle', 'Handle Reconciliation Center', 'finance'),
  (4016, 'payment:refund:approve', 'Approve Refunds and Withdraws', 'payment'),
  (4017, 'ap:supplier:manage', 'Manage Suppliers', 'ap'),
  (4018, 'ap:supplier:view', 'View Suppliers', 'ap'),
  (4019, 'ap:payable:view', 'View Payables', 'ap'),
  (4020, 'ap:payout:execute', 'Execute AP Payout Bridge', 'ap'),
  (4021, 'owner:manage', 'Manage Owners', 'owner'),
  (4022, 'owner:view', 'View Owners', 'owner'),
  (4023, 'owner:settlement:calculate', 'Calculate Owner Settlements', 'owner'),
  (4024, 'owner:settlement:approve', 'Approve Owner Settlements', 'owner'),
  (4041, 'agreement:approve', 'Approve Agreement', 'agreement'),
  (4042, 'agreement:sign', 'Sign Agreement', 'agreement'),
  (4043, 'agreement:terminate', 'Terminate Agreement', 'agreement'),
  (4044, 'agreement:party:view', 'View Agreement Parties', 'agreement'),
  (4045, 'agreement:party:manage', 'Manage Agreement Parties', 'agreement'),
  (4046, 'agreement:party:change', 'Change Agreement Party', 'agreement'),
  (4047, 'agreement:resource-transfer:create', 'Create Resource Transfer', 'agreement'),
  (4048, 'agreement:resource-transfer:approve', 'Approve Resource Transfer', 'agreement'),
  (4049, 'parking:vehicle:bind', 'Bind Parking Vehicle', 'agreement'),
  (4050, 'invoice:apply', 'Apply Invoice', 'invoice'),
  (4051, 'invoice:red-flush', 'Red Flush Invoice', 'invoice'),
  (4052, 'invoice:email:send', 'Send Invoice Email', 'invoice'),
  (4053, 'invoice:email:view-history', 'View Invoice Email History', 'invoice'),
  (4054, 'platform:integration:retry', 'Retry Integration Tasks', 'integration'),
  (4055, 'audit:view', 'View Audit Logs', 'audit'),
  (4056, 'tax:rule:manage', 'Manage Tax Rules', 'tax'),
  (4057, 'tax:rule:publish', 'Publish Tax Rules', 'tax'),
  (4058, 'finance:deposit:view', 'View Security Deposits', 'finance'),
  (4059, 'finance:deposit:settle', 'Settle Security Deposits', 'finance'),
  (4060, 'finance:deposit:refund', 'Refund Security Deposits', 'finance'),
  (4061, 'billing:utility-tariff:manage', 'Manage Utility Tariffs', 'billing'),
  (4062, 'payment:view', 'View Payment Orders', 'payment'),
  (4063, 'payment:create', 'Create Payment Orders', 'payment'),
  (4064, 'payment:refund:apply', 'Apply Payment Refunds', 'payment'),
  (4065, 'payment:query-provider', 'Query Payment Provider', 'payment'),
  (4066, 'finance:manual-collection', 'Manual Collection & Allocation', 'finance'),
  (4067, 'finance:receivable:view', 'View Finance Receivables', 'finance'),
  (4068, 'ap:payment-request:create', 'Create AP Payment Requests', 'ap'),
  (4069, 'owner:settlement:view', 'View Owner Settlement Batches', 'owner'),
  (4070, 'crm:quotation:create', 'Create and Send CRM Quotations', 'crm'),
  (4071, 'crm:quotation:approve', 'Accept CRM Quotations', 'crm'),
  (4072, 'notification:rule:view', 'View Notification Rules & Preferences', 'notification'),
  (4073, 'notification:rule:manage', 'Manage Notification Rules & Preferences', 'notification'),
  (4074, 'notification:template:view', 'View & Preview Notification Templates', 'notification'),
  (4075, 'notification:template:manage', 'Manage Notification Templates', 'notification'),
  (4076, 'notification:provider:manage', 'Manage Notification Provider Configs', 'notification'),
  (4077, 'notification:delivery:view', 'View Notification Deliveries', 'notification'),
  (4078, 'notification:delivery:retry', 'Enqueue & Retry Notification Deliveries', 'notification'),
  (4079, 'finance:allocation:reverse', 'Reverse Finance Allocations', 'finance'),
  (4080, 'finance:unidentified:view', 'View Unidentified Receipts', 'finance'),
  (4081, 'finance:unidentified:claim', 'Claim Unidentified Receipts', 'finance'),
  (4082, 'finance:unidentified:refund', 'Refund Unidentified Receipts', 'finance'),
  (4083, 'payment:close', 'Close Payment Orders', 'payment'),
  (4084, 'payment:merchant:view', 'View Payment Merchants', 'payment'),
  (4085, 'payment:merchant:manage', 'Manage Payment Merchants', 'payment'),
  (4086, 'parking:view', 'View Parking Spaces', 'asset'),
  (4087, 'parking:manage', 'Manage Parking Spaces', 'asset'),
  (4088, 'utility:meter:manage', 'Manage Utility Meters', 'asset'),
  (4089, 'utility:reading:submit', 'Submit Utility Meter Readings', 'asset'),
  (4090, 'utility:reading:verify', 'Verify Utility Meter Readings', 'asset'),
  (4091, 'utility:reading:correct', 'Correct Utility Meter Readings', 'asset');

INSERT IGNORE INTO role_permission (role_id, permission_id) VALUES
  (3001, 4015), (3001, 4016), (3001, 4017), (3001, 4018), (3001, 4019),
  (3001, 4020), (3001, 4021), (3001, 4022), (3001, 4023), (3001, 4024),
  (3001, 4041), (3001, 4042), (3001, 4043), (3001, 4044), (3001, 4045),
  (3001, 4046), (3001, 4047), (3001, 4048), (3001, 4049),
  (3001, 4050), (3001, 4051), (3001, 4052), (3001, 4053),
  (3001, 4054), (3001, 4055), (3001, 4056), (3001, 4057),
  (3001, 4058), (3001, 4059), (3001, 4060), (3001, 4061),
  (3001, 4062), (3001, 4063), (3001, 4064), (3001, 4065), (3001, 4066), (3001, 4067), (3001, 4068), (3001, 4069),
  (3001, 4070), (3001, 4071), (3001, 4072), (3001, 4073), (3001, 4074), (3001, 4075), (3001, 4076), (3001, 4077),
  (3001, 4078), (3001, 4079), (3001, 4080), (3001, 4081), (3001, 4082), (3001, 4083), (3001, 4084), (3001, 4085),
  (3001, 4086), (3001, 4087), (3001, 4088), (3001, 4089), (3001, 4090), (3001, 4091),
  (3011, 4058), (3011, 4059), (3011, 4060), (3011, 4061),
  (3011, 4062), (3011, 4063), (3011, 4064), (3011, 4065), (3011, 4066), (3011, 4067),
  (3012, 4008), (3012, 4055), (3012, 4058), (3012, 4059), (3012, 4060), (3012, 4061),
  (3012, 4062), (3012, 4064), (3012, 4065), (3012, 4067), (3012, 4068), (3012, 4069),
  (3012, 4079), (3012, 4080), (3012, 4081), (3012, 4082), (3012, 4084),
  (3013, 4058), (3013, 4070), (3013, 4086), (3013, 4087), (3013, 4088), (3013, 4089), (3013, 4090);

INSERT IGNORE INTO tenant_user_membership (id, tenant_id, user_id, employee_no, display_name, status, version) VALUES
  (5011, 100, 1002, 'EMP-1002', '林出纳（财务）',   'ACTIVE', 0),
  (5012, 100, 1003, 'EMP-1003', '陈复核（财务审核）', 'ACTIVE', 0),
  (5013, 100, 1004, 'EMP-1004', '王管家（资产运营）', 'ACTIVE', 0),
  (5014, 100, 1005, 'EXT-1005', '赵师傅（外部维修）', 'ACTIVE', 0),
  (5015, 100, 1006, 'CUS-1006', '李租客（普通用户）', 'ACTIVE', 0);

INSERT IGNORE INTO user_role (tenant_id, membership_id, role_id) VALUES
  (100, 5011, 3011),
  (100, 5012, 3012),
  (100, 5013, 3013),
  (100, 5014, 3014),
  (100, 5015, 3015);

-- =====================================================================
-- 1. alop_asset: base assets, resource units, listings, certificates & ownership
-- =====================================================================
USE alop_asset;

INSERT IGNORE INTO asset
  (id, tenant_id, asset_code, asset_name, asset_type, ownership_type, operation_mode,
   country_code, province_code, city_code, district_code, address, longitude, latitude,
   status, management_team_id, created_by, created_at, updated_by, updated_at, version, deleted, org_id)
VALUES
  (101, 100, 'AST-SH-001', '上海云杉静安中心', 'BUILDING', 'SELF_OWNED', 'SELF_OPERATED',
   'CN', '310000', 'SHANGHAI', '310106', '上海市静安区南京西路1601号', 121.4485000, 31.2244000,
   'ACTIVE', NULL, 1001, NOW(3), 1001, NOW(3), 0, 0, 6002),
  (201, 100, 'AST-BJ-001', '北京国贸云杉大厦', 'BUILDING', 'SELF_OWNED', 'SELF_OPERATED',
   'CN', '110000', 'BEIJING', '110105', '北京市朝阳区建国门外大街1号', 116.4586000, 39.9088000,
   'ACTIVE', NULL, 1001, NOW(3), 1001, NOW(3), 0, 0, 6005),
  (301, 100, 'AST-SZ-001', '深圳湾云杉创投中心', 'BUILDING', 'SELF_OWNED', 'SELF_OPERATED',
   'CN', '440000', 'SHENZHEN', '440305', '深圳市南山区科技园南区8号', 113.9438000, 22.5333000,
   'ACTIVE', NULL, 1001, NOW(3), 1001, NOW(3), 0, 0, 6003),
  (401, 100, 'AST-HZ-001', '杭州钱江云杉公馆', 'BUILDING', 'SELF_OWNED', 'SELF_OPERATED',
   'CN', '330000', 'HANGZHOU', '330102', '杭州市上城区富春路701号', 120.2134000, 30.2520000,
   'ACTIVE', NULL, 1001, NOW(3), 1001, NOW(3), 0, 0, 6002),
  (501, 100, 'AST-CD-001', '成都金融城云杉广场', 'BUILDING', 'SELF_OWNED', 'SELF_OPERATED',
   'CN', '510000', 'CHENGDU', '510107', '成都市武侯区天府大道北段966号', 104.0658000, 30.5784000,
   'ACTIVE', NULL, 1001, NOW(3), 1001, NOW(3), 0, 0, 6005);

INSERT IGNORE INTO resource_unit
  (id, tenant_id, asset_id, space_id, resource_code, resource_name, resource_type, area, capacity,
   rentable, sellable, physical_status, sale_status, version, deleted, created_at, updated_at)
VALUES
  (9001, 100, 101, NULL, 'APT-A802',    '云杉公寓 · 静安精选 Loft',        'APARTMENT_UNIT', 58.50, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9002, 100, 101, NULL, 'SUITE-B1201', '中环商务中心 A座 · 12F 精装办公', 'OFFICE_UNIT',    145.00, 20, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9003, 100, 101, NULL, 'SHOP-C103',   '梧桐里街区 · 1F 临街旺铺',        'RETAIL_SHOP',    86.00, 10, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9004, 100, 101, NULL, 'PARK-P208',   '云杉 B2 充电桩专属车位',          'PARKING_SPACE',  15.00, 1, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9005, 100, 101, NULL, 'APT-D405',    '静安青年公寓 · 阳光开间',         'APARTMENT_UNIT', 36.00, 1, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9006, 100, 101, NULL, 'APT-E1602',   '云杉华府 · 南北通透两居',         'APARTMENT_UNIT', 96.00, 4, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9007, 100, 101, NULL, 'APT-F1108',   '苏河湾公寓 · 景观一居',           'APARTMENT_UNIT', 66.00, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9008, 100, 101, NULL, 'APT-G903',    '云杉公馆 · 地铁口两居',           'APARTMENT_UNIT', 82.00, 3, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9101, 100, 201, NULL, 'BJ-GM1806',   '国贸云杉公寓 · CBD 一居',         'APARTMENT_UNIT', 64.00, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9102, 100, 201, NULL, 'BJ-SJ601',    '双井公寓 · 温馨精装一居',         'APARTMENT_UNIT', 56.00, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9103, 100, 201, NULL, 'BJ-WJ902',    '望京国际大厦 · 16F 办公',         'OFFICE_UNIT',    168.00, 24, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9201, 100, 301, NULL, 'SZ-NS1205',   '南山科技园 · 精装公寓',           'APARTMENT_UNIT', 52.00, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9202, 100, 301, NULL, 'SZ-FT2201',   '福田中心 · 南北通透两居',         'APARTMENT_UNIT', 89.00, 3, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9301, 100, 401, NULL, 'HZ-QJ1508',   '钱江新城 · 轻奢一居',             'APARTMENT_UNIT', 62.00, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9302, 100, 401, NULL, 'HZ-WL806',    '未来科技城 · 创客 Loft',          'APARTMENT_UNIT', 48.00, 2, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3)),
  (9401, 100, 501, NULL, 'CD-JR1002',   '金融城 · 品质套二公寓',           'APARTMENT_UNIT', 84.00, 3, 1, 0, 'AVAILABLE', 'NOT_FOR_SALE', 0, 0, NOW(3), NOW(3));

INSERT IGNORE INTO resource_listing_profile
  (resource_unit_id, tenant_id, city_code, city_name, monthly_rent, orientation, distance_meters,
   nearby_landmark, district_name, longitude, latitude, highlights, listing_status, data_version,
   updated_at, cover_file_id, cover_url, gallery_json, prelisted)
VALUES
  (9001, 100, 'SHANGHAI', '上海', 5200.00,  'SOUTH',       300, '静安寺地铁站', '静安区', 121.4485000, 31.2244000, '朝南采光,拎包入住', 'PUBLISHED', 1, NOW(3), NULL, 'http://localhost:49000/alop-listings-public/t/100/listing/9001/cover-loft.jpg',    NULL, 0),
  (9002, 100, 'SHANGHAI', '上海', 18800.00, 'SOUTHEAST',   480, '南京西路商圈', '静安区', 121.4510000, 31.2260000, '甲级写字楼,精装交付', 'PUBLISHED', 1, NOW(3), NULL, 'http://localhost:49000/alop-listings-public/t/100/listing/9002/cover-office.jpg',  NULL, 0),
  (9003, 100, 'SHANGHAI', '上海', 14500.00, 'SOUTH',       620, '梧桐里步行街', '静安区', 121.4460000, 31.2220000, '沿街展示面宽',      'PUBLISHED', 1, NOW(3), NULL, 'http://localhost:49000/alop-listings-public/t/100/listing/9003/cover-shop.jpg',    NULL, 0),
  (9004, 100, 'SHANGHAI', '上海', 680.00,   'NORTH',       150, '云杉地下车库', '静安区', 121.4485000, 31.2244000, '快充车位',          'PUBLISHED', 1, NOW(3), NULL, 'http://localhost:49000/alop-listings-public/t/100/listing/9004/cover-parking.jpg', NULL, 0),
  (9005, 100, 'SHANGHAI', '上海', 3400.00,  'EAST',        420, '静安寺地铁站', '静安区', 121.4490000, 31.2250000, '青年社区',          'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0),
  (9006, 100, 'SHANGHAI', '上海', 8600.00,  'NORTH_SOUTH', 850, '静安公园',     '静安区', 121.4470000, 31.2230000, '南北通透',          'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0),
  (9007, 100, 'SHANGHAI', '上海', 6400.00,  'SOUTHEAST',   380, '苏河湾万象天地', '静安区', 121.4720000, 31.2440000, '景观视野',        'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0),
  (9008, 100, 'SHANGHAI', '上海', 7600.00,  'SOUTH',       520, '汉中路地铁站', '静安区', 121.4580000, 31.2420000, '双轨交汇',          'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0),
  (9101, 100, 'BEIJING',  '北京', 6800.00,  'SOUTH',       320, '国贸地铁站',   '朝阳区', 116.4586000, 39.9088000, 'CBD核心',           'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0),
  (9102, 100, 'BEIJING',  '北京', 5900.00,  'SOUTH',       380, '双井地铁站',   '朝阳区', 116.4620000, 39.8930000, '精装一居',          'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0),
  (9103, 100, 'BEIJING',  '北京', 21600.00, 'SOUTHEAST',   460, '望京SOHO',     '朝阳区', 116.4800000, 39.9960000, '整层办公',          'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0),
  (9201, 100, 'SHENZHEN', '深圳', 5600.00,  'SOUTH',       280, '高新园地铁站', '南山区', 113.9438000, 22.5333000, '步行可达大厂',      'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0),
  (9202, 100, 'SHENZHEN', '深圳', 9400.00,  'NORTH_SOUTH', 350, '市民中心',     '福田区', 114.0590000, 22.5430000, '品质两居',          'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0),
  (9301, 100, 'HANGZHOU', '杭州', 4900.00,  'SOUTH',       360, '市民中心地铁站', '上城区', 120.2134000, 30.2520000, '钱塘江景',        'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0),
  (9302, 100, 'HANGZHOU', '杭州', 3800.00,  'SOUTHEAST',   420, 'EFC欧美金融城', '余杭区', 120.0030000, 30.2810000, '创客Loft',         'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0),
  (9401, 100, 'CHENGDU',  '成都', 3600.00,  'SOUTH',       310, '金融城地铁站', '武侯区', 104.0658000, 30.5784000, '品质套二',          'PUBLISHED', 1, NOW(3), NULL, NULL, NULL, 0);

INSERT IGNORE INTO offering
  (id, tenant_id, offering_code, resource_unit_id, source_valuation_id, offering_name, offering_type,
   pricing_model, currency, base_price, guidance_price, minimum_price, valid_from, valid_to,
   minimum_duration_minutes, maximum_duration_minutes, status, version)
VALUES
  (1, 100, 'OFF-DEMO-9001', 9001, NULL, '云杉公寓 A802 长租方案', 'LEASE',
   'MONTHLY', 'CNY', 5200.00, 5200.00, 4800.00, '2025-01-01 00:00:00.000', '2028-12-31 23:59:59.000',
   43200, 525600, 'ACTIVE', 0);

INSERT IGNORE INTO asset_certificate
  (id, tenant_id, asset_id, resource_unit_id, cert_type, cert_no, owner_unit_name,
   issuing_authority, cert_area, usage_type, issued_date, expire_date,
   encumbrance_status, status, file_id, remark, version, created_at, updated_at)
VALUES
  (980101, 100, 101, NULL, 'REAL_ESTATE', '沪(2024)静安不动产权第008812号',
   '上海云杉资产管理有限公司', '上海市静安区自然资源局', 2680.50, '公寓/商办综合',
   '2024-03-15', '2074-03-14', 'CLEAR', 'ACTIVE', NULL, '上海总部主楼不动产权证（演示）', 0, NOW(), NOW()),
  (980102, 100, 201, NULL, 'REAL_ESTATE', '京(2023)朝阳不动产权第015429号',
   '北京云杉置业有限公司', '北京市规划和自然资源委员会', 1920.00, '商业办公',
   '2023-06-01', '2027-02-15', 'CLEAR', 'ACTIVE', NULL, '即将到期年检提醒（演示）', 0, NOW(), NOW()),
  (980103, 100, 301, 9201, 'FIRE_SAFETY', '深消验(2025)第0398号',
   '深圳湾创投物业有限公司', '深圳市消防救援支队', 860.00, '长租公寓',
   '2025-01-10', '2027-01-25', 'MORTGAGED', 'ACTIVE', NULL, '抵押融资备案（演示）', 0, NOW(), NOW());

INSERT IGNORE INTO asset_ownership_unit
  (id, tenant_id, asset_id, resource_unit_id, owner_ref_type, owner_ref_id,
   owner_unit_name, owner_credit_code, ownership_ratio, is_primary,
   effective_from, effective_to, status, version, created_at, updated_at)
VALUES
  (980201, 100, 101, NULL, 'ORG_UNIT', 1001,
   '上海云杉资产管理有限公司', '91310106MA1DEMO001', 60.00, 1,
   '2024-01-01', NULL, 'ACTIVE', 0, NOW(), NOW()),
  (980202, 100, 101, NULL, 'PROPERTY_OWNER', 986001,
   '云杉资管一号联合基金', '91310115MA1DEMO002', 40.00, 0,
   '2024-01-01', NULL, 'ACTIVE', 0, NOW(), NOW()),
  (980203, 100, 201, NULL, 'ORG_UNIT', 1002,
   '北京云杉置业有限公司', '91110105MA0DEMO003', 100.00, 1,
   '2023-06-01', NULL, 'ACTIVE', 0, NOW(), NOW());

-- =====================================================================
-- 2. alop_crm: customers, leads, opportunities
-- =====================================================================
USE alop_crm;

INSERT IGNORE INTO customer
  (id, tenant_id, customer_no, customer_type, customer_name, phone_ciphertext, phone_hash,
   email, company_name, source, customer_level, credit_level, owner_user_id, owner_team_id,
   status, version, created_at, updated_at)
VALUES
  (1001, 100, 'CUS-DEMO-1001', 'PERSON', 'Alice Operations', 'ENC::138****8001', 'hash_alice_1001',
   'alice@demo.local', NULL, 'MINIAPP', 'VIP', 'A', 1001, 1, 'ACTIVE', 0, NOW(), NOW()),
  (981002, 100, 'CUS-DEMO-1002', 'ENTERPRISE', '星河科技有限公司', 'ENC::139****6620', 'hash_ent_1002',
   'admin@xinghe-demo.local', '星河科技有限公司', 'REFERRAL', 'VIP', 'AA', 1001, 1, 'ACTIVE', 0, NOW(), NOW()),
  (981003, 100, 'CUS-DEMO-1003', 'PERSON', '陈思远', 'ENC::137****3318', 'hash_per_1003',
   'chen@demo.local', NULL, 'ONLINE_AD', 'NORMAL', 'A', 1001, 1, 'ACTIVE', 0, NOW(), NOW()),
  (981004, 100, 'CUS-DEMO-1004', 'ENTERPRISE', '青禾文化传媒', 'ENC::136****9087', 'hash_ent_1004',
   'ops@qinghe-demo.local', '青禾文化传媒工作室', 'BROKER', 'IMPORTANT', 'A', 1001, 1, 'ACTIVE', 0, NOW(), NOW());

INSERT IGNORE INTO crm_lead
  (id, tenant_id, lead_no, source, name, phone_ciphertext, phone_hash, email, company,
   requirement, owner_user_id, owner_team_id, status, first_contact_due_at, version, created_at, updated_at)
VALUES
  (981101, 100, 'LD-DEMO-001', 'MINIAPP', '林佳琪', 'ENC::135****1102', 'hash_ld_1',
   'lin@demo.local', NULL, '意向静安 Loft 一居室，预算 5000-6000/月', 1001, 1, 'NEW', DATE_ADD(NOW(), INTERVAL 4 HOUR), 0, NOW(), NOW()),
  (981102, 100, 'LD-DEMO-002', 'REFERRAL', '周明辉', 'ENC::139****2203', 'hash_ld_2',
   'zhou@demo.local', '远景智能', '需要 150㎡ 精装办公空间，要求近地铁', 1001, 1, 'CONTACTED', DATE_ADD(NOW(), INTERVAL 2 HOUR), 0, NOW(), NOW()),
  (981103, 100, 'LD-DEMO-003', 'ONLINE_AD', '王语嫣', 'ENC::138****4405', 'hash_ld_3',
   'wang@demo.local', '悦享咖啡', '寻找 80㎡ 临街商铺，计划 2 个月内开业', 1001, 1, 'QUALIFIED', NOW(), 0, NOW(), NOW()),
  (981104, 100, 'LD-DEMO-004', 'BROKER', '张伟', 'ENC::136****7788', 'hash_ld_4',
   'zhang@demo.local', '云图设计', '望京商圈独立办公室，租赁期 2 年', 1001, 1, 'CONVERTED', NOW(), 0, NOW(), NOW());

INSERT IGNORE INTO opportunity
  (id, tenant_id, opportunity_no, customer_id, opportunity_type, budget_min, budget_max,
   required_area_min, required_area_max, expected_start, expected_end, preferred_region,
   owner_user_id, stage, stage_enter_at, version)
VALUES
  (981201, 100, 'OPP-DEMO-001', 981002, 'LEASE', 18000.00, 26000.00, 140.00, 200.00,
   '2027-01-15 00:00:00', '2029-01-14 23:59:59', '上海静安/黄浦', 1001, 'NEGOTIATION', NOW(), 0),
  (981202, 100, 'OPP-DEMO-002', 981003, 'LEASE', 4800.00, 6200.00, 50.00, 70.00,
   '2027-01-01 00:00:00', '2027-12-31 23:59:59', '上海静安', 1001, 'VIEWING', NOW(), 0),
  (981203, 100, 'OPP-DEMO-003', 981004, 'LEASE', 12000.00, 16000.00, 80.00, 110.00,
   '2027-02-01 00:00:00', '2029-01-31 23:59:59', '北京朝阳', 1001, 'DISCOVERY', NOW(), 0);

-- =====================================================================
-- 3. alop_billing: bills & bill_items for Alice (userId=1001)
-- =====================================================================
USE alop_billing;

INSERT IGNORE INTO bill
  (id, tenant_id, bill_no, agreement_id, customer_id, period_start, period_end,
   original_amount, adjustment_amount, payable_amount, due_date, status, issued_at, version)
VALUES
  (982001, 100, 'BILL-DEMO-202612-01', 988001, 1001, '2026-12-01 00:00:00', '2026-12-31 23:59:59',
   5520.00, 0.00, 5520.00, '2026-12-31', 'UNPAID', '2026-12-01 09:00:00', 0),
  (982002, 100, 'BILL-DEMO-202611-02', 988001, 1001, '2026-11-01 00:00:00', '2026-11-30 23:59:59',
   300.00, 0.00, 300.00, '2026-12-10', 'OVERDUE', '2026-12-01 09:30:00', 0),
  (982003, 100, 'BILL-DEMO-202611-01', 988001, 1001, '2026-11-01 00:00:00', '2026-11-30 23:59:59',
   5520.00, 0.00, 5520.00, '2026-11-30', 'PAID', '2026-11-01 09:00:00', 1),
  (982004, 100, 'BILL-DEMO-202610-01', 988001, 1001, '2026-10-01 00:00:00', '2026-10-31 23:59:59',
   5520.00, 0.00, 5520.00, '2026-10-31', 'PAID', '2026-10-01 09:00:00', 1);

INSERT IGNORE INTO bill_item
  (id, tenant_id, bill_id, charge_type, description, quantity, unit_price,
   original_amount, discount_amount, final_amount, source_rule_id, source_meter_reading_id,
   source_tariff_plan_id, usage_quantity, usage_unit, calculation_trace)
VALUES
  (982101, 100, 982001, 'RENT', '云杉公寓 A802 12月租金', 1.00, 5200.00, 5200.00, 0.00, 5200.00, 0, 0, 0, 1.00, 'MONTH', JSON_OBJECT('rule', 'MONTHLY_RENT')),
  (982102, 100, 982001, 'PROPERTY_FEE', '12月物业管理费', 1.00, 320.00, 320.00, 0.00, 320.00, 0, 0, 0, 1.00, 'MONTH', JSON_OBJECT('rule', 'PROPERTY_FLAT')),
  (982103, 100, 982002, 'REPAIR', '卫生间龙头更换维修费（材料+人工）', 1.00, 300.00, 300.00, 0.00, 300.00, 0, 0, 0, 1.00, 'ORDER', JSON_OBJECT('workOrderNo', 'WO-DEMO-QUOTED-01')),
  (982104, 100, 982003, 'RENT', '云杉公寓 A802 11月租金', 1.00, 5200.00, 5200.00, 0.00, 5200.00, 0, 0, 0, 1.00, 'MONTH', JSON_OBJECT('rule', 'MONTHLY_RENT')),
  (982105, 100, 982003, 'PROPERTY_FEE', '11月物业管理费', 1.00, 320.00, 320.00, 0.00, 320.00, 0, 0, 0, 1.00, 'MONTH', JSON_OBJECT('rule', 'PROPERTY_FLAT'));

-- Rent pricing rule templates (V102)
INSERT IGNORE INTO rent_pricing_rule
  (id, tenant_id, rule_code, rule_name, charge_mode, unit_price, currency,
   payment_cycle, free_rent_days, escalation_rate_pct, escalation_interval_months,
   late_fee_daily_rate_pct, grace_days, rounding_mode, status,
   effective_from, effective_to, remark, version, created_at, updated_at)
VALUES
  (982501, 100, 'RENT-APT-STD', '长租公寓标准月付（年递增3%）', 'FIXED_MONTHLY', 5200.000000, 'CNY',
   'MONTHLY', 0, 3.0000, 12, 0.0500, 3, 'HALF_UP', 'ACTIVE',
   '2026-01-01', NULL, '住宅标准合同模板：到期前3天提醒，逾期第4天起按万五计收违约金', 0, NOW(), NOW()),
  (982502, 100, 'RENT-OFFICE-Q', '商办写字楼按面积季付（免租30天+年递增5%）', 'UNIT_AREA_MONTHLY', 120.000000, 'CNY',
   'QUARTERLY', 30, 5.0000, 12, 0.0500, 5, 'HALF_UP', 'ACTIVE',
   '2026-01-01', NULL, '适用于科技园及甲级商办，首期默认免租30天装修期', 0, NOW(), NOW()),
  (982503, 100, 'RENT-RETAIL-D', '底商按日坪效年付（免租45天+年递增6%）', 'UNIT_AREA_DAILY', 6.800000, 'CNY',
   'ANNUAL', 45, 6.0000, 12, 0.0800, 5, 'CEIL', 'ACTIVE',
   '2026-01-01', NULL, '沿街商业铺位按元/㎡/天折算月租（×30）', 0, NOW(), NOW());

-- Utility tariff plans + tiers + policy extensions (V102)
INSERT IGNORE INTO utility_tariff_plan
  (id, tenant_id, tariff_code, tariff_name, utility_type, pricing_mode, currency,
   unit_code, version_no, effective_from, effective_to, status, created_at, updated_at)
VALUES
  (982601, 100, 'WATER-RES-TIER', '上海居民阶梯水价（含公摊损耗3%）', 'WATER', 'TIERED', 'CNY',
   'M3', 1, '2026-01-01 00:00:00', NULL, 'ACTIVE', NOW(), NOW()),
  (982602, 100, 'ELEC-COM-TOU', '商办峰平谷分时电价（示例倍率1）', 'ELECTRICITY', 'TIME_OF_USE', 'CNY',
   'KWH', 1, '2026-01-01 00:00:00', NULL, 'ACTIVE', NOW(), NOW()),
  (982603, 100, 'ELEC-APT-FLAT', '长租公寓民电一口价', 'ELECTRICITY', 'FLAT', 'CNY',
   'KWH', 1, '2026-01-01 00:00:00', NULL, 'ACTIVE', NOW(), NOW()),
  (982604, 100, 'GAS-RES-FLAT', '居民天然气平价标准', 'GAS', 'FLAT', 'CNY',
   'M3', 1, '2026-01-01 00:00:00', NULL, 'ACTIVE', NOW(), NOW());

INSERT IGNORE INTO utility_tariff_tier
  (id, tenant_id, tariff_plan_id, tier_no, threshold_from, threshold_to, time_bucket, unit_price)
VALUES
  (982701, 100, 982601, 1, 0.00000000, 15.00000000, NULL, 3.45000000),
  (982702, 100, 982601, 2, 15.00000000, 25.00000000, NULL, 4.83000000),
  (982703, 100, 982601, 3, 25.00000000, NULL, NULL, 5.83000000),
  (982704, 100, 982602, 1, 0.00000000, NULL, 'PEAK', 1.28000000),
  (982705, 100, 982602, 2, 0.00000000, NULL, 'FLAT', 0.85000000),
  (982706, 100, 982602, 3, 0.00000000, NULL, 'VALLEY', 0.42000000),
  (982707, 100, 982603, 1, 0.00000000, NULL, 'FLAT', 0.68000000),
  (982708, 100, 982604, 1, 0.00000000, NULL, 'FLAT', 3.20000000);

INSERT IGNORE INTO utility_tariff_policy_ext
  (tariff_plan_id, tenant_id, meter_multiplier_default, loss_factor_pct, allocation_method,
   min_charge_amount, peak_hours_desc, remark, version, updated_at)
VALUES
  (982601, 100, 1.0000, 3.0000, 'DIRECT', 10.00, NULL, '含二次供水与管网3%合理损耗，最低收费10元/月', 0, NOW()),
  (982602, 100, 1.0000, 5.0000, 'DIRECT', 0.00, '峰 08:00-11:00,18:00-21:00；平 06:00-08:00,11:00-18:00,21:00-22:00；谷 22:00-06:00', '大表互感器现场可覆盖倍率；含5%变压器线损', 0, NOW()),
  (982603, 100, 1.0000, 0.0000, 'DIRECT', 0.00, NULL, '独表直计公寓标准电价', 0, NOW()),
  (982604, 100, 1.0000, 0.0000, 'DIRECT', 0.00, NULL, '退租抄表与月度账单共用默认单价', 0, NOW());

-- =====================================================================
-- 4. alop_finance: receivables linked to Alice's bills
-- =====================================================================
USE alop_finance;

INSERT IGNORE INTO receivable
  (id, tenant_id, receivable_no, customer_id, agreement_id, bill_id, charge_type, due_date,
   original_amount, adjustment_amount, receivable_amount, allocated_amount, outstanding_amount,
   status, version, created_at, updated_at)
VALUES
  (983001, 100, 'AR-DEMO-202612-01', 1001, 988001, 982001, 'RENT', '2026-12-31',
   5520.00, 0.00, 5520.00, 0.00, 5520.00, 'OPEN', 0, NOW(), NOW()),
  (983002, 100, 'AR-DEMO-202611-02', 1001, 988001, 982002, 'REPAIR', '2026-12-10',
   300.00, 0.00, 300.00, 0.00, 300.00, 'OVERDUE', 0, NOW(), NOW()),
  (983003, 100, 'AR-DEMO-202611-01', 1001, 988001, 982003, 'RENT', '2026-11-30',
   5520.00, 0.00, 5520.00, 5520.00, 0.00, 'SETTLED', 1, NOW(), NOW());

INSERT IGNORE INTO collection_record
  (id, tenant_id, collection_no, customer_id, collection_type, source_type, source_id,
   currency, amount, allocated_amount, unallocated_amount, collection_date, status, version)
VALUES
  (984001, 100, 'COL-DEMO-202611-01', 1001, 'ONLINE', 'PAYMENT', 984901,
   'CNY', 5520.00, 5520.00, 0.00, DATE_SUB(NOW(), INTERVAL 15 DAY), 'ALLOCATED', 1);

INSERT IGNORE INTO payment_allocation
  (id, tenant_id, collection_id, receivable_id, allocation_amount, allocation_type,
   operator_id, allocated_at, status)
VALUES
  (984101, 100, 984001, 983003, 5520.00, 'AUTO', 1001, DATE_SUB(NOW(), INTERVAL 15 DAY), 'POSTED');

-- =====================================================================
-- 5. alop_payment: payment_order & withdraw_order for Alice
-- =====================================================================
USE alop_payment;

INSERT IGNORE INTO payment_order
  (id, tenant_id, payment_no, customer_id, payment_scene, channel, currency, amount,
   subject, description, intent_hash, status, paid_at, last_status_source, idempotency_key,
   version, created_by, created_at, updated_at)
VALUES
  (984001, 100, 'PAY-DEMO-202611-01', 1001, 'BILL_PAYMENT', 'WECHAT', 'CNY', 5520.00,
   '云杉公寓 A802 11月租金及物业费', '微信支付已核销', 'hash_pay_demo_01', 'SUCCEEDED',
   '2026-11-25 14:22:00', 'CALLBACK', 'idem-pay-demo-01', 1, 1001, NOW(), NOW()),
  (984002, 100, 'PAY-DEMO-202612-01', 1001, 'BILL_PAYMENT', 'ALIPAY', 'CNY', 5520.00,
   '云杉公寓 A802 12月租金及物业费', '待用户支付', 'hash_pay_demo_02', 'PAYING',
   NULL, 'CREATE', 'idem-pay-demo-02', 0, 1001, NOW(), NOW());

INSERT IGNORE INTO withdraw_order
  (id, tenant_id, withdraw_no, applicant_user_id, source_type, source_id, channel,
   merchant_mode, credential_ref, amount, currency, payee_name, payee_account_masked,
   payee_bank_name, original_payment_no, status, reviewed_by, reviewed_at, finished_at,
   version, created_at, updated_at)
VALUES
  (984101, 100, 'WD-DEMO-ALICE-01', 1001, 'DEPOSIT_REFUND', 988001, 'WECHAT_TRANSFER',
   'TENANT_DIRECT', 'vault://tenant-100/wechat', 2000.00, 'CNY', 'Alice Operations', '****8001',
   NULL, 'PAY-DEMO-202611-01', 'PENDING_REVIEW', NULL, NULL, NULL, 0, NOW(), NOW()),
  (984102, 100, 'WD-DEMO-ALICE-02', 1001, 'OVERPAYMENT_REFUND', 982003, 'ALIPAY_TRANSFER',
   'TENANT_DIRECT', 'vault://tenant-100/alipay', 320.00, 'CNY', 'Alice Operations', '****3210',
   NULL, 'PAY-DEMO-202611-01', 'SUCCEEDED', 1001, NOW(), NOW(), 2, NOW(), NOW());

-- =====================================================================
-- 6. alop_operations: work orders, charges & dispatches for Alice
-- =====================================================================
USE alop_operations;

INSERT IGNORE INTO operation_work_order
  (id, tenant_id, work_order_no, work_order_type, resource_unit_id, customer_id, agreement_id,
   priority, status, assignee_id, sla_due_at, description, version, created_at, updated_at)
VALUES
  (985001, 100, 'WO-DEMO-QUOTED-01', 'REPAIR', 9001, 1001, 988001,
   'HIGH', 'IN_PROGRESS', 2001, DATE_ADD(NOW(), INTERVAL 12 HOUR),
   '主卧卫生间龙头漏水，需更换陶瓷阀芯及软管（已报价待确认）', 0, NOW(), NOW()),
  (985002, 100, 'WO-DEMO-FREE-02', 'REPAIR', 9001, 1001, 988001,
   'MEDIUM', 'OPEN', NULL, DATE_ADD(NOW(), INTERVAL 24 HOUR),
   '客厅阳台推拉门轨道松动（房屋质保期内免费维修）', 0, NOW(), NOW()),
  (985003, 100, 'WO-DEMO-DONE-03', 'MAINTENANCE', 9001, 1001, 988001,
   'LOW', 'COMPLETED', 2001, DATE_SUB(NOW(), INTERVAL 2 DAY),
   '季度空调滤网深度清洗与制冷巡检', 1, DATE_SUB(NOW(), INTERVAL 3 DAY), NOW()),
  (985004, 100, 'WO-DEMO-OPEN-04', 'INSPECTION', 9002, 1001, 988001,
   'MEDIUM', 'OPEN', NULL, DATE_ADD(NOW(), INTERVAL 48 HOUR),
   '走廊感应吸顶灯偶发闪烁，建议安排电工排查', 0, NOW(), NOW());

INSERT IGNORE INTO work_order_charge
  (id, tenant_id, work_order_id, charge_mode, payer_type, responsibility_reason,
   material_fee, labor_fee, total_amount, vendor_settle_amount, currency, payment_status,
   bill_id, ap_payable_id, user_confirmed_at, version, updated_at)
VALUES
  (985101, 100, 985001, 'PAID', 'TENANT', '租客日常使用损耗（陶瓷阀芯+软管更换）',
   120.00, 180.00, 300.00, 150.00, 'CNY', 'QUOTED', 982002, 987101, NULL, 0, NOW()),
  (985102, 100, 985002, 'FREE', 'PROPERTY', '建筑结构与质保期内免费维护',
   0.00, 0.00, 0.00, 80.00, 'CNY', 'NOT_REQUIRED', NULL, NULL, NOW(), 0, NOW()),
  (985103, 100, 985003, 'FREE', 'PROPERTY', '年度预防性保养计划',
   0.00, 0.00, 0.00, 120.00, 'CNY', 'NOT_REQUIRED', NULL, 987103, NOW(), 0, NOW());

INSERT IGNORE INTO work_order_dispatch
  (id, tenant_id, work_order_id, dispatch_mode, assignee_type, assignee_id, supplier_id,
   status, respond_deadline_at, accepted_at, arrived_at, completed_at, warranty_days, version, updated_at)
VALUES
  (985201, 100, 985001, 'ASSIGNED', 'EXTERNAL_FREELANCER', 2001, 987001,
   'ARRIVED', DATE_ADD(NOW(), INTERVAL 6 HOUR), DATE_SUB(NOW(), INTERVAL 2 HOUR), NOW(), NULL, 90, 0, NOW()),
  (985202, 100, 985002, 'POOL', 'EXTERNAL_FREELANCER', NULL, NULL,
   'OFFERED', DATE_ADD(NOW(), INTERVAL 18 HOUR), NULL, NULL, NULL, 30, 0, NOW()),
  (985203, 100, 985003, 'ASSIGNED', 'EXTERNAL_FREELANCER', 2001, 987003,
   'COMPLETED', DATE_SUB(NOW(), INTERVAL 2 DAY), DATE_SUB(NOW(), INTERVAL 3 DAY), DATE_SUB(NOW(), INTERVAL 2 DAY), DATE_SUB(NOW(), INTERVAL 2 DAY), 60, 1, NOW());

-- =====================================================================
-- 7. alop_ap: suppliers & payables
-- =====================================================================
USE alop_ap;

INSERT IGNORE INTO supplier
  (id, tenant_id, supplier_no, supplier_name, supplier_type, tax_no, bank_name,
   bank_account_ciphertext, bank_account_hash, status, version, created_at, updated_at)
VALUES
  (987001, 100, 'SUP-DEMO-001', '华东精修维修队', 'MAINTENANCE', '91310104MA1SUP001', '招商银行上海静安支行',
   'ENC::6214****1108', 'hash_sup_001', 'ACTIVE', 0, NOW(), NOW()),
  (987002, 100, 'SUP-DEMO-002', '星辰保洁服务有限公司', 'CLEANING', '91310115MA1SUP002', '工商银行上海浦东支行',
   'ENC::6222****4421', 'hash_sup_002', 'ACTIVE', 0, NOW(), NOW()),
  (987003, 100, 'SUP-DEMO-003', '蓝天空调维保中心', 'HVAC', '91310106MA1SUP003', '建设银行上海南京西路支行',
   'ENC::6217****8892', 'hash_sup_003', 'ACTIVE', 0, NOW(), NOW());

INSERT IGNORE INTO payable
  (id, tenant_id, payable_no, supplier_id, source_type, source_id, currency,
   original_amount, adjustment_amount, payable_amount, paid_amount, outstanding_amount,
   due_date, status, version, created_at, updated_at)
VALUES
  (987101, 100, 'AP-DEMO-202612-01', 987001, 'WORK_ORDER_DISPATCH', 985201, 'CNY',
   150.00, 0.00, 150.00, 0.00, 150.00, '2026-12-31', 'OPEN', 0, NOW(), NOW()),
  (987102, 100, 'AP-DEMO-202612-02', 987002, 'SERVICE_CONTRACT', 1002, 'CNY',
   4800.00, 0.00, 4800.00, 0.00, 4800.00, '2027-01-05', 'APPROVED', 0, NOW(), NOW()),
  (987103, 100, 'AP-DEMO-202611-01', 987003, 'WORK_ORDER_DISPATCH', 985203, 'CNY',
   120.00, 0.00, 120.00, 120.00, 0.00, '2026-12-05', 'PAID', 1, NOW(), NOW());

-- =====================================================================
-- 8. alop_owner_settlement: owners, agreements & settlement batches
-- =====================================================================
USE alop_owner_settlement;

INSERT IGNORE INTO property_owner
  (id, tenant_id, owner_no, owner_type, owner_name, tax_no, status, version, created_at, updated_at)
VALUES
  (986001, 100, 'OWN-DEMO-001', 'ENTERPRISE', '云杉资管一号联合基金', '91310115MA1OWN001', 'ACTIVE', 0, NOW(), NOW()),
  (986002, 100, 'OWN-DEMO-002', 'INDIVIDUAL', '李明', NULL, 'ACTIVE', 0, NOW(), NOW());

INSERT IGNORE INTO owner_operating_agreement
  (id, tenant_id, owner_id, asset_id, agreement_no, effective_from, effective_to, status, version, created_at, updated_at)
VALUES
  (986101, 100, 986001, 101, 'OOA-DEMO-101', '2024-01-01 00:00:00', '2028-12-31 23:59:59', 'ACTIVE', 0, NOW(), NOW()),
  (986102, 100, 986002, 201, 'OOA-DEMO-201', '2023-06-01 00:00:00', '2027-05-31 23:59:59', 'ACTIVE', 0, NOW(), NOW());

INSERT IGNORE INTO owner_settlement_batch
  (id, tenant_id, batch_no, owner_id, period_start, period_end,
   gross_eligible_amount, deduction_amount, payable_amount, currency, status, version, created_at, updated_at)
VALUES
  (986201, 100, 'OSB-DEMO-202611-01', 986001, '2026-11-01', '2026-11-30',
   42000.00, 4200.00, 37800.00, 'CNY', 'APPROVED', 1, NOW(), NOW()),
  (986202, 100, 'OSB-DEMO-202612-01', 986002, '2026-12-01', '2026-12-31',
   21600.00, 2160.00, 19440.00, 'CNY', 'CALCULATED', 0, NOW(), NOW());

INSERT IGNORE INTO owner_settlement_item
  (id, tenant_id, batch_id, source_type, source_id, gross_amount, deduction_amount, settlement_amount, calculation_trace_json)
VALUES
  (986301, 100, 986201, 'RECEIVABLE', 983003, 42000.00, 4200.00, 37800.00, JSON_OBJECT('managementFeeRate', '10%')),
  (986302, 100, 986202, 'RECEIVABLE', 983001, 21600.00, 2160.00, 19440.00, JSON_OBJECT('managementFeeRate', '10%'));

-- =====================================================================
-- 9. alop_notification: templates & deliveries
-- =====================================================================
USE alop_notification;

INSERT IGNORE INTO notification_template
  (id, tenant_id, template_code, channel, category, version_no, subject_template,
   body_template, plain_text_template, status, created_at)
VALUES
  (988501, 100, 'BILL_DUE_REMIND', 'SMS', 'BILLING', 1, '账单即将到期提醒',
   '您的账单 {{billNo}} 金额 ¥{{amount}} 将于 {{dueDate}} 到期，请及时缴纳。',
   '您的账单即将到期，请及时缴纳。', 'ACTIVE', NOW()),
  (988502, 100, 'WORK_ORDER_QUOTED', 'APP_PUSH', 'OPERATIONS', 1, '报修工单已出具报价',
   '报修工单 {{workOrderNo}} 已完成定损报价，总金额 ¥{{amount}}，请前往 App 确认。',
   '报修工单已出具报价，请前往 App 确认。', 'ACTIVE', NOW()),
  (988503, 100, 'WITHDRAW_SUCCEEDED', 'EMAIL', 'PAYMENT', 1, '提现到账通知',
   '您申请的提现单 {{withdrawNo}}（¥{{amount}}）已打款成功，请注意查收。',
   '您的提现申请已打款成功。', 'ACTIVE', NOW());

INSERT IGNORE INTO notification_message
  (id, tenant_id, message_no, category, business_type, business_id, business_event_id,
   rule_code, trigger_key, recipient_ref_type, recipient_ref_id, status, priority,
   scheduled_at, completed_at, dedup_key, trace_id, created_at, updated_at)
VALUES
  (988701, 100, 'MSG-DEMO-202612-01', 'BILLING', 'BILL', 982001, 'evt-demo-bill-01',
   'BILL_DUE_SOON', 'BILL:982001:DUE', 'CUSTOMER', 1001, 'SENT', 100,
   NOW(3), NULL, 'demo:bill:982001:due', 'seed-msg-1', DATE_SUB(NOW(3), INTERVAL 2 HOUR), NOW(3)),
  (988702, 100, 'MSG-DEMO-202612-02', 'OPERATIONS', 'WORK_ORDER', 985001, 'evt-demo-wo-01',
   'WORK_ORDER_QUOTED', 'WORK_ORDER:985001:QUOTED', 'CUSTOMER', 1001, 'SENT', 100,
   NOW(3), NULL, 'demo:wo:985001:quoted', 'seed-msg-2', DATE_SUB(NOW(3), INTERVAL 1 HOUR), NOW(3)),
  (988703, 100, 'MSG-DEMO-202612-03', 'AGREEMENT', 'AGREEMENT', 988003, 'evt-demo-ag-03',
   'AGREEMENT_EXPIRING', 'AGREEMENT:988003:EXPIRING', 'CUSTOMER', 1001, 'READ', 100,
   DATE_SUB(NOW(3), INTERVAL 1 DAY), DATE_SUB(NOW(3), INTERVAL 12 HOUR), 'demo:ag:988003:exp', 'seed-msg-3',
   DATE_SUB(NOW(3), INTERVAL 1 DAY), NOW(3)),
  (988704, 100, 'MSG-DEMO-202612-04', 'INVOICE', 'INVOICE', 992001, 'evt-demo-inv-01',
   'INVOICE_ISSUED', 'invoice.invoice.issued.v1', 'CUSTOMER', 1001, 'CREATED', 100,
   NOW(3), NULL, 'demo:inv:992001:issued', 'seed-msg-4',
   DATE_SUB(NOW(3), INTERVAL 10 MINUTE), NOW(3));

INSERT IGNORE INTO notification_delivery
  (id, tenant_id, notification_message_id, channel, template_code, template_version,
   recipient_type, recipient_address_ciphertext, recipient_address_hash, provider_code,
   provider_message_id, provider_request_no, status, result_uncertain, retry_count,
   sent_at, delivered_at, version, created_at, updated_at)
VALUES
  (988601, 100, 988701, 'SMS', 'BILL_DUE_REMIND', 1, 'CUSTOMER',
   'ENC::138****8001', 'hash_alice_1001', 'LOCAL_MOCK', 'msg_demo_001', 'req_demo_001',
   'DELIVERED', 0, 0, NOW(), NOW(), 0, NOW(), NOW()),
  (988602, 100, 988702, 'APP_PUSH', 'WORK_ORDER_QUOTED', 1, 'CUSTOMER',
   'ENC::uid:1001', 'hash_uid_1001', 'LOCAL_MOCK', 'msg_demo_002', 'req_demo_002',
   'SENT', 0, 0, NOW(), NULL, 0, NOW(), NOW());

-- =====================================================================
-- 10. alop_search: full-text search documents (MySQL fallback index)
-- =====================================================================
USE alop_search;

INSERT IGNORE INTO search_document
  (id, tenant_id, doc_type, doc_id, title, keywords, status, source_event_id, source_version, updated_at)
VALUES
  (989001, 100, 'LISTING', 411142394910670848, 'Northgate Plaza A 精装联合办公单元 UNIT-985581',
   'Northgate Plaza 办公 精装 近地铁 120平米', 'PUBLISHED', 'seed-es-1', 1, NOW()),
  (989002, 100, 'LISTING', 9001, '云杉公寓 A802 朝南采光 Loft',
   '云杉 公寓 Loft 上海 静安 朝南 5200 地铁300m', 'PUBLISHED', 'seed-es-2', 1, NOW()),
  (989003, 100, 'LISTING', 9002, '中环商务中心 A座 12F 精装办公室',
   '中环 商务 办公 上海 145平米 18800', 'PUBLISHED', 'seed-es-3', 1, NOW()),
  (989004, 100, 'WORK_ORDER', 985001, 'WO-DEMO-QUOTED-01 主卧卫生间龙头漏水维修',
   '报修 龙头 漏水 卫生间 待确认报价 300', 'OPEN', 'seed-wo-1', 1, NOW()),
  (989005, 100, 'LISTING', 9103, '望京国际大厦 16F 整层办公空间',
   '望京 北京 办公 168平米 21600', 'PUBLISHED', 'seed-es-5', 1, NOW());

-- =====================================================================
-- 11. alop_agreement: sample lease agreements for Alice (userId=1001)
-- =====================================================================
USE alop_agreement;

INSERT IGNORE INTO agreement
  (id, tenant_id, agreement_no, agreement_type, customer_id,
   source_opportunity_id, source_quotation_version_id, source_reservation_id, previous_agreement_id,
   sign_time, start_time, end_time, currency, total_amount, deposit_amount,
   status, expiry_stage, workflow_instance_id, version, created_at, updated_at)
VALUES
  (988001, 100, 'AGR-2026-DEMO-01', 'LEASE', 1001,
   NULL, 1, 1, NULL,
   NOW(3), '2026-01-01 00:00:00.000', '2026-12-31 23:59:59.000', 'CNY', 72000.00, 12000.00,
   'ACTIVE', 'NONE', 'wf-agr-demo-01', 1, NOW(3), NOW(3)),
  (988002, 100, 'AGR-2026-DEMO-02', 'LEASE', 1001,
   NULL, 2, 2, NULL,
   NULL, '2027-01-01 00:00:00.000', '2027-12-31 23:59:59.000', 'CNY', 96000.00, 16000.00,
   'PENDING_APPROVAL', 'NONE', 'wf-agr-demo-02', 0, NOW(3), NOW(3)),
  (988003, 100, 'AGR-2026-MOVE-OUT', 'LEASE', 1001,
   NULL, 3, 3, NULL,
   NOW(3), '2025-12-01 00:00:00.000', '2026-12-31 23:59:59.000', 'CNY', 60000.00, 15000.00,
   'EFFECTIVE', 'NONE', 'wf-agr-demo-03', 1, NOW(3), NOW(3)),
  (988004, 100, 'AGR-REN-PRE-988003-5424', 'RENEWAL', 1001,
   NULL, 4, 4, 988003,
   NULL, '2027-01-01 00:00:00.000', '2027-12-31 23:59:59.000', 'CNY', 64800.00, 16000.00,
   'DRAFT', 'NONE', NULL, 0, NOW(3), NOW(3));

INSERT IGNORE INTO handover_order
  (id, tenant_id, handover_no, agreement_id, handover_type, planned_at, completed_at, status, signed_file_id)
VALUES
  (988901, 100, 'HO-2026-DEMO-01', 988001, 'MOVE_IN', '2026-01-01 10:00:00.000', '2026-01-01 11:30:00.000', 'COMPLETED', NULL),
  (988903, 100, 'HO-OUT-988003-01', 988003, 'MOVE_OUT', NOW(3), NULL, 'IN_PROGRESS', NULL);

INSERT IGNORE INTO agreement_item
  (id, tenant_id, agreement_id, resource_unit_id, offering_id, start_time, end_time,
   unit_price, quantity, discount_amount, amount, effective_from, effective_to, status)
VALUES
  (988103, 100, 988003, 9001, 1, '2025-12-01 00:00:00.000', '2026-12-31 23:59:59.000',
   5000.00000000, 12.000000, 0.00, 60000.00, '2025-12-01 00:00:00.000', '2026-12-31 23:59:59.000', 'ACTIVE');

INSERT IGNORE INTO handover_item
  (id, tenant_id, handover_order_id, item_type, item_name, before_value, after_value, amount, evidence_file_id)
VALUES
  (988931, 100, 988903, 'WATER_METER', '水表退租抄表（¥4.50/吨）', '120.5', '138.5', 81.00, NULL),
  (988932, 100, 988903, 'ELECTRIC_METER', '电表退租抄表（¥0.85/度）', '1420', '1620', 170.00, NULL);

USE alop_finance;
INSERT IGNORE INTO security_deposit_account
  (id, tenant_id, agreement_id, customer_id, currency, required_amount, received_amount,
   deducted_amount, refunded_amount, reserved_refund_amount, available_balance, status, version, created_at, updated_at)
VALUES
  (986001, 100, 988001, 1001, 'CNY', 12000.00, 12000.00, 0.00, 0.00, 0.00, 12000.00, 'HELD', 0, NOW(3), NOW(3)),
  (986003, 100, 988003, 1001, 'CNY', 15000.00, 15000.00, 251.00, 14749.00, 0.00, 0.00, 'CLOSED', 2, NOW(3), NOW(3));

INSERT IGNORE INTO security_deposit_transaction
  (id, tenant_id, deposit_account_id, transaction_type, source_type, source_id, amount, currency,
   occurred_at, reason, idempotency_key, created_by, created_at)
VALUES
  (986101, 100, 986001, 'RECEIPT',   'AGREEMENT', 988001, 12000.00, 'CNY', NOW(3), '签约收取履约押金', 'seed-dep-988001', 1001, NOW(3)),
  (986103, 100, 986003, 'RECEIPT',   'AGREEMENT', 988003, 15000.00, 'CNY', NOW(3), '签约收取履约押金', 'seed-dep-988003', 1001, NOW(3)),
  (986104, 100, 986003, 'DEDUCTION', 'HANDOVER',  988903,   251.00, 'CNY', NOW(3), '退租水电抄表扣款（水¥81+电¥170）', 'seed-dep-988003-ded', 1001, NOW(3)),
  (986105, 100, 986003, 'REFUND',    'AGREEMENT', 988003, 14749.00, 'CNY', NOW(3), '退租结算退还余款并结清押金', 'seed-dep-988003-ref', 1001, NOW(3));

-- =====================================================================
-- 12. alop_invoice: sample electronic invoice for Alice (userId=1001)
-- =====================================================================
USE alop_invoice;

INSERT IGNORE INTO invoice_application
  (id, tenant_id, application_no, customer_id, invoice_type, title,
   tax_no_ciphertext, bank_name, bank_account_ciphertext, registered_address, registered_phone_ciphertext,
   requested_amount, status, submitted_by, submitted_at, approved_by, approved_at,
   provider_request_no, version, delivery_mode, delivery_email_ciphertext, delivery_email_hash)
VALUES
  (991001, 100, 'INVAPP-2026-DEMO-01', 1001, 'VAT_NORMAL_E', 'Acme Demo Corp',
   NULL, 'CMB Shanghai Branch', NULL, 'Shanghai JingAn District', NULL,
   6000.00, 'ISSUED', 1001, NOW(3), 1001, NOW(3),
   'REQ-DEMO-INV-01', 1, 'NONE', NULL, NULL),
  (991002, 100, 'INVAPP-2026-DEMO-02', 1001, 'VAT_SPECIAL', '星辰科技有限公司',
   NULL, '招商银行上海静安支行', NULL, '上海市静安区南京西路1601号', NULL,
   5520.00, 'SUBMITTED', 1001, NOW(3), NULL, NULL,
   NULL, 0, 'NONE', NULL, NULL);

INSERT IGNORE INTO invoice_application_item
  (id, tenant_id, application_id, allocation_id, requested_amount)
VALUES
  (991102, 100, 991002, 984101, 5520.00);

INSERT IGNORE INTO invoice
  (id, tenant_id, invoice_no, application_id, provider, provider_invoice_id,
   invoice_type, blue_or_red, amount, tax_amount, status, issued_at,
   pdf_file_id, ofd_file_id, version, created_at, updated_at, created_by, updated_by)
VALUES
  (992001, 100, 'INV-2026-DEMO-01', 991001, 'NUONUO', 'NUO-DEMO-001',
   'VAT_NORMAL_E', 'BLUE', 6000.00, 339.62, 'ISSUED', NOW(3),
   NULL, NULL, 1, NOW(3), NOW(3), 1001, 1001);

INSERT IGNORE INTO invoice_provider_file
  (id, tenant_id, invoice_id, provider, provider_serial_no,
   pdf_url, ofd_url, xml_url, img_urls, url_source, synced_at, expires_at, version)
VALUES
  (992101, 100, 992001, 'NUONUO', 'NUO-DEMO-001',
   'https://inv.jss.com.cn/fp/INV-2026-DEMO-01.pdf',
   'https://inv.jss.com.cn/fp/INV-2026-DEMO-01.ofd',
   'https://inv.jss.com.cn/fp/INV-2026-DEMO-01.xml',
   NULL, 'QUERY_API', NOW(3), NULL, 0);

-- =====================================================================
-- 13. alop_workflow: pending approval tasks for Admin approval center
-- =====================================================================
USE alop_workflow;

INSERT IGNORE INTO workflow_instance
  (id, tenant_id, instance_id, process_key, process_version,
   business_type, business_id, starter_id, status, variables_json, version, started_at, completed_at)
VALUES
  (993001, 100, 'wf-leave-demo-02', 'hr-leave-approval', 1,
   'HR_LEAVE', 995002, 1004, 'RUNNING', '{"days":2.0,"leaveType":"ANNUAL"}', 0, NOW(), NULL),
  (993002, 100, 'wf-agr-demo-02', 'lease-approval', 1,
   'AGREEMENT', 988002, 1004, 'RUNNING', '{"totalAmount":96000,"agreementNo":"AGR-2026-DEMO-02"}', 0, NOW(), NULL),
  (993003, 100, 'wf-wo-quote-demo-01', 'work-order-quote-approval', 1,
   'WORK_ORDER_CHARGE', 985001, 1004, 'APPROVED', '{"amountLevel":"NORMAL","workOrderNo":"WO-DEMO-QUOTED-01"}', 1, DATE_SUB(NOW(), INTERVAL 1 HOUR), NOW());

INSERT IGNORE INTO workflow_task
  (id, tenant_id, workflow_instance_id, task_key, task_name, assignee_role, assignee_id,
   status, decision, comment, version, created_at, completed_at)
VALUES
  (994001, 100, 993001, 'approver', 'Leave Approval - Manager (2.0d)', 'TENANT_ADMIN', NULL,
   'PENDING', NULL, NULL, 0, NOW(), NULL),
  (994002, 100, 993002, 'approver', 'Agreement Approval - AGR-2026-DEMO-02', 'TENANT_ADMIN', NULL,
   'PENDING', NULL, NULL, 0, NOW(), NULL);

-- =====================================================================
-- 14. alop_operations: sample HR leave requests (hr_leave_request)
-- =====================================================================
USE alop_operations;

INSERT IGNORE INTO hr_leave_request
  (id, tenant_id, request_no, applicant_user_id, leave_type,
   start_time, end_time, days, reason, attachment_file_id,
   status, workflow_instance_id, approver_id, approved_at, reject_reason,
   version, created_at, updated_at)
VALUES
  (995001, 100, 'LV-2026-DEMO-01', 1001, 'PERSONAL',
   '2026-12-28 09:00:00.000', '2026-12-28 18:00:00.000', 1.0, 'Family errands', NULL,
   'DRAFT', NULL, NULL, NULL, NULL,
   0, NOW(3), NOW(3)),
  (995002, 100, 'LV-2026-DEMO-02', 1004, 'ANNUAL',
   '2026-12-29 09:00:00.000', '2026-12-30 18:00:00.000', 2.0, 'Year-end annual leave', NULL,
   'PENDING', 'wf-leave-demo-02', NULL, NULL, NULL,
   0, NOW(3), NOW(3));

-- =====================================================================
-- 15. alop_organization: department hierarchy, teams & member bindings
-- =====================================================================
USE alop_organization;

INSERT IGNORE INTO organization_unit
  (id, tenant_id, parent_id, org_code, org_name, org_type, path, level_no, status)
VALUES
  (6001, 100, NULL, 'HQ',         '云杉资管总部', 'COMPANY',    '/6001/',      1, 'ACTIVE'),
  (6002, 100, 6001, 'DEPT-OPS',   '资产运营部',   'DEPARTMENT', '/6001/6002/', 2, 'ACTIVE'),
  (6003, 100, 6001, 'DEPT-FIN',   '财务结算部',   'DEPARTMENT', '/6001/6003/', 2, 'ACTIVE'),
  (6004, 100, 6001, 'DEPT-ENG',   '工程维修部',   'DEPARTMENT', '/6001/6004/', 2, 'ACTIVE'),
  (6005, 100, 6001, 'DEPT-SALES', '招商租赁部',   'DEPARTMENT', '/6001/6005/', 2, 'ACTIVE');

INSERT IGNORE INTO management_team
  (id, tenant_id, team_code, team_name, status)
VALUES
  (6101, 100, 'TEAM-SH-CORE', '上海静安运营团队', 'ACTIVE'),
  (6102, 100, 'TEAM-BJ-CBD',  '北京国贸招商团队', 'ACTIVE');

INSERT IGNORE INTO membership_department_rel
  (id, tenant_id, membership_id, org_id, is_primary, title, status, created_at, updated_at)
VALUES
  (6201, 100, 5001, 6001, 1, '负责人',   'ACTIVE', NOW(3), NOW(3)),
  (6202, 100, 5001, 6005, 0, '兼管招商', 'ACTIVE', NOW(3), NOW(3)),
  (6203, 100, 5011, 6003, 1, '出纳',     'ACTIVE', NOW(3), NOW(3)),
  (6204, 100, 5012, 6003, 1, '复核',     'ACTIVE', NOW(3), NOW(3)),
  (6205, 100, 5013, 6002, 1, '主管',     'ACTIVE', NOW(3), NOW(3)),
  (6206, 100, 5013, 6005, 0, '兼职带看', 'ACTIVE', NOW(3), NOW(3)),
  (6207, 100, 5014, 6004, 1, '维修技师', 'ACTIVE', NOW(3), NOW(3));

UPDATE alop_iam.tenant_user_membership SET primary_org_id = 6001 WHERE tenant_id = 100 AND user_id = 1001 AND primary_org_id IS NULL;
UPDATE alop_iam.tenant_user_membership SET primary_org_id = 6003 WHERE tenant_id = 100 AND user_id = 1002 AND primary_org_id IS NULL;
UPDATE alop_iam.tenant_user_membership SET primary_org_id = 6003 WHERE tenant_id = 100 AND user_id = 1003 AND primary_org_id IS NULL;
UPDATE alop_iam.tenant_user_membership SET primary_org_id = 6002 WHERE tenant_id = 100 AND user_id = 1004 AND primary_org_id IS NULL;
UPDATE alop_iam.tenant_user_membership SET primary_org_id = 6004 WHERE tenant_id = 100 AND user_id = 1005 AND primary_org_id IS NULL;

-- =====================================================================
-- 16. alop_tax / alop_integration / alop_file: VAT rules, tasks & quota
-- =====================================================================
USE alop_tax;
INSERT IGNORE INTO tax_category (id, tenant_id, category_code, category_name, status, created_at, updated_at) VALUES
  (7001, 100, 'LEASE_SERVICE',     '住宅/商业租赁服务', 'ACTIVE', NOW(3), NOW(3)),
  (7002, 100, 'PROPERTY_FEE',      '物业管理服务',      'ACTIVE', NOW(3), NOW(3)),
  (7003, 100, 'PARKING_FEE',       '停车位租赁服务',    'ACTIVE', NOW(3), NOW(3)),
  (7004, 100, 'UTILITY_WATER',     '自来水代收转付',    'ACTIVE', NOW(3), NOW(3)),
  (7005, 100, 'UTILITY_ELECTRIC',        '电力代收转付',      'ACTIVE', NOW(3), NOW(3)),
  (7006, 100, 'REPAIR_SERVICE',          '工程维修服务',      'ACTIVE', NOW(3), NOW(3)),
  (7007, 100, 'RENT_VAT',                '租金增值税',        'ACTIVE', NOW(3), NOW(3)),
  (7008, 100, 'PROPERTY_MANAGEMENT_FEE', '物业管理费',        'ACTIVE', NOW(3), NOW(3));

INSERT IGNORE INTO tax_rule
  (id, tenant_id, jurisdiction_code, tax_category_code, tax_mode, tax_rate, effective_from, effective_to, version_no, status, created_at, updated_at)
VALUES
  (7101, 100, 'CN', 'LEASE_SERVICE',           'VAT_EXCLUSIVE', 0.09000000, '2026-01-01 00:00:00.000', NULL, 0, 'ACTIVE', NOW(3), NOW(3)),
  (7102, 100, 'CN', 'PROPERTY_FEE',            'VAT_EXCLUSIVE', 0.06000000, '2026-01-01 00:00:00.000', NULL, 0, 'ACTIVE', NOW(3), NOW(3)),
  (7103, 100, 'CN', 'PARKING_FEE',             'VAT_EXCLUSIVE', 0.09000000, '2026-01-01 00:00:00.000', NULL, 0, 'ACTIVE', NOW(3), NOW(3)),
  (7104, 100, 'CN', 'UTILITY_WATER',           'VAT_EXCLUSIVE', 0.03000000, '2026-01-01 00:00:00.000', NULL, 0, 'ACTIVE', NOW(3), NOW(3)),
  (7105, 100, 'CN', 'UTILITY_ELECTRIC',        'VAT_EXCLUSIVE', 0.13000000, '2026-01-01 00:00:00.000', NULL, 0, 'ACTIVE', NOW(3), NOW(3)),
  (7106, 100, 'CN', 'REPAIR_SERVICE',          'VAT_EXCLUSIVE', 0.06000000, '2026-01-01 00:00:00.000', NULL, 0, 'ACTIVE', NOW(3), NOW(3)),
  (7107, 100, 'CN', 'RENT_VAT',                'VAT_EXCLUSIVE', 0.09000000, '2026-01-01 00:00:00.000', NULL, 0, 'ACTIVE', NOW(3), NOW(3)),
  (7108, 100, 'CN', 'PROPERTY_MANAGEMENT_FEE', 'VAT_EXCLUSIVE', 0.06000000, '2026-01-01 00:00:00.000', NULL, 0, 'ACTIVE', NOW(3), NOW(3));

USE alop_integration;
INSERT IGNORE INTO integration_task
  (id, tenant_id, task_type, business_type, business_id, event_id, trace_id, status, retry_count, last_error_code, last_error_message, owner_user_id, manual_required, created_at, updated_at)
VALUES
  (8101, 100, 'INVOICE_SYNC', 'INVOICE', 980501, 'evt-demo-inv-1', 'trc-demo-001', 'FAILED', 2, 'UPSTREAM_TIMEOUT', '诺诺开票平台响应超时（演示任务，可点击重试或标记解决）', 1001, 0, NOW(3), NOW(3)),
  (8102, 100, 'PAYMENT_NOTIFY', 'PAYMENT', 980601, 'evt-demo-pay-1', 'trc-demo-002', 'MANUAL_REQUIRED', 3, 'SIGNATURE_MISMATCH', '渠道回执验签失败，需人工核验后解决（演示任务）', 1001, 1, NOW(3), NOW(3));

USE alop_file;
INSERT IGNORE INTO tenant_storage_quota (tenant_id, max_storage_bytes, used_storage_bytes, version)
VALUES (100, 10737418240, 0, 0);

-- =====================================================================
-- 17. Cross-service DataScope org_id bindings & RustFS media showcase
-- =====================================================================
UPDATE alop_asset.asset SET org_id = 6002 WHERE tenant_id = 100 AND id IN (101, 401) AND org_id IS NULL;
UPDATE alop_asset.asset SET org_id = 6005 WHERE tenant_id = 100 AND id IN (201, 501) AND org_id IS NULL;
UPDATE alop_asset.asset SET org_id = 6003 WHERE tenant_id = 100 AND id = 301 AND org_id IS NULL;
UPDATE alop_crm.customer SET org_id = 6002 WHERE tenant_id = 100 AND id IN (1001, 981004) AND org_id IS NULL;
UPDATE alop_crm.customer SET org_id = 6005 WHERE tenant_id = 100 AND id = 981002 AND org_id IS NULL;
UPDATE alop_crm.customer SET org_id = 6003 WHERE tenant_id = 100 AND id = 981003 AND org_id IS NULL;
UPDATE alop_billing.bill SET org_id = 6002 WHERE tenant_id = 100 AND id = 982001 AND org_id IS NULL;
UPDATE alop_billing.bill SET org_id = 6005 WHERE tenant_id = 100 AND id = 982002 AND org_id IS NULL;
UPDATE alop_billing.bill SET org_id = 6003 WHERE tenant_id = 100 AND id IN (982003, 982004) AND org_id IS NULL;

USE alop_asset;
INSERT IGNORE INTO resource_media
  (id, tenant_id, asset_id, resource_unit_id, file_id, media_type, room_tag, public_url, thumb_url, is_cover, sort_order, caption, status, version, created_at, updated_at)
VALUES
  (91001, 100, 101, 9001, NULL, 'IMAGE',      'LIVING',     'http://localhost:49000/alop-listings-public/t/100/listing/9001/cover-loft.jpg',    'http://localhost:49000/alop-listings-public/t/100/listing/9001/cover-loft.jpg',    1, 1, '朝南阳光 Loft 主视觉', 'ACTIVE', 0, NOW(3), NOW(3)),
  (91002, 100, 101, 9001, NULL, 'IMAGE',      'BEDROOM',    'http://localhost:49000/alop-listings-public/t/100/listing/9001/living-apt.jpg',    'http://localhost:49000/alop-listings-public/t/100/listing/9001/living-apt.jpg',    0, 2, '精装卧室实景',         'ACTIVE', 0, NOW(3), NOW(3)),
  (91003, 100, 101, 9001, NULL, 'FLOOR_PLAN', 'FLOOR_PLAN', 'http://localhost:49000/alop-listings-public/t/100/listing/9001/office-ref.jpg',    'http://localhost:49000/alop-listings-public/t/100/listing/9001/office-ref.jpg',    0, 3, '功能分区参考',         'ACTIVE', 0, NOW(3), NOW(3)),
  (91004, 100, 101, 9002, NULL, 'IMAGE',      'LIVING',     'http://localhost:49000/alop-listings-public/t/100/listing/9002/cover-office.jpg',  'http://localhost:49000/alop-listings-public/t/100/listing/9002/cover-office.jpg',  1, 1, '12F 精装办公空间',     'ACTIVE', 0, NOW(3), NOW(3)),
  (91005, 100, 101, 9003, NULL, 'IMAGE',      'SHOPFRONT',  'http://localhost:49000/alop-listings-public/t/100/listing/9003/cover-shop.jpg',    'http://localhost:49000/alop-listings-public/t/100/listing/9003/cover-shop.jpg',    1, 1, '1F 临街旺铺实景',      'ACTIVE', 0, NOW(3), NOW(3)),
  (91006, 100, 101, 9004, NULL, 'IMAGE',      'PARKING',    'http://localhost:49000/alop-listings-public/t/100/listing/9004/cover-parking.jpg', 'http://localhost:49000/alop-listings-public/t/100/listing/9004/cover-parking.jpg', 1, 1, 'B2 充电桩专属车位',    'ACTIVE', 0, NOW(3), NOW(3));

INSERT IGNORE INTO listing_media
  (id, tenant_id, listing_id, resource_unit_id, source_media_id, channel, file_id, media_type, room_tag, public_url, thumb_url, is_cover, sort_order, caption, watermarked, status, version, created_at, updated_at)
VALUES
  (92001, 100, 9001, 9001, 91001, 'MINIAPP', NULL, 'IMAGE',      'LIVING',     'http://localhost:49000/alop-listings-public/t/100/listing/9001/cover-loft.jpg',    'http://localhost:49000/alop-listings-public/t/100/listing/9001/cover-loft.jpg',    1, 1, '朝南阳光 Loft 主视觉', 0, 'ACTIVE', 0, NOW(3), NOW(3)),
  (92002, 100, 9001, 9001, 91002, 'MINIAPP', NULL, 'IMAGE',      'BEDROOM',    'http://localhost:49000/alop-listings-public/t/100/listing/9001/living-apt.jpg',    'http://localhost:49000/alop-listings-public/t/100/listing/9001/living-apt.jpg',    0, 2, '精装卧室实景',         0, 'ACTIVE', 0, NOW(3), NOW(3)),
  (92003, 100, 9001, 9001, 91003, 'MINIAPP', NULL, 'FLOOR_PLAN', 'FLOOR_PLAN', 'http://localhost:49000/alop-listings-public/t/100/listing/9001/office-ref.jpg',    'http://localhost:49000/alop-listings-public/t/100/listing/9001/office-ref.jpg',    0, 3, '功能分区参考',         0, 'ACTIVE', 0, NOW(3), NOW(3)),
  (92004, 100, 9002, 9002, 91004, 'MINIAPP', NULL, 'IMAGE',      'LIVING',     'http://localhost:49000/alop-listings-public/t/100/listing/9002/cover-office.jpg',  'http://localhost:49000/alop-listings-public/t/100/listing/9002/cover-office.jpg',  1, 1, '12F 精装办公空间',     0, 'ACTIVE', 0, NOW(3), NOW(3)),
  (92005, 100, 9003, 9003, 91005, 'MINIAPP', NULL, 'IMAGE',      'SHOPFRONT',  'http://localhost:49000/alop-listings-public/t/100/listing/9003/cover-shop.jpg',    'http://localhost:49000/alop-listings-public/t/100/listing/9003/cover-shop.jpg',    1, 1, '1F 临街旺铺实景',      0, 'ACTIVE', 0, NOW(3), NOW(3)),
  (92006, 100, 9004, 9004, 91006, 'MINIAPP', NULL, 'IMAGE',      'PARKING',    'http://localhost:49000/alop-listings-public/t/100/listing/9004/cover-parking.jpg', 'http://localhost:49000/alop-listings-public/t/100/listing/9004/cover-parking.jpg', 1, 1, 'B2 充电桩专属车位',    0, 'ACTIVE', 0, NOW(3), NOW(3));

UPDATE resource_listing_profile SET cover_url = 'http://localhost:49000/alop-listings-public/t/100/listing/9001/cover-loft.jpg'    WHERE tenant_id = 100 AND resource_unit_id = 9001 AND cover_url IS NULL;
UPDATE resource_listing_profile SET cover_url = 'http://localhost:49000/alop-listings-public/t/100/listing/9002/cover-office.jpg'  WHERE tenant_id = 100 AND resource_unit_id = 9002 AND cover_url IS NULL;
UPDATE resource_listing_profile SET cover_url = 'http://localhost:49000/alop-listings-public/t/100/listing/9003/cover-shop.jpg'    WHERE tenant_id = 100 AND resource_unit_id = 9003 AND cover_url IS NULL;
UPDATE resource_listing_profile SET cover_url = 'http://localhost:49000/alop-listings-public/t/100/listing/9004/cover-parking.jpg' WHERE tenant_id = 100 AND resource_unit_id = 9004 AND cover_url IS NULL;
"""

ES_LISTINGS = [
    {"id": "100:9001", "tenantId": 100, "resourceUnitId": 9001, "assetId": 101, "resourceCode": "APT-A802", "title": "云杉公寓 · 静安精选 Loft", "resourceType": "APARTMENT_UNIT", "cityCode": "SHANGHAI", "cityName": "上海", "monthlyRent": 5200.0, "area": 58.5, "orientation": "SOUTH", "distanceMeters": 300, "coverUrl": "http://localhost:49000/alop-listings-public/t/100/listing/9001/cover-loft.jpg", "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9002", "tenantId": 100, "resourceUnitId": 9002, "assetId": 101, "resourceCode": "SUITE-B1201", "title": "中环商务中心 A座 · 12F 精装办公", "resourceType": "OFFICE_UNIT", "cityCode": "SHANGHAI", "cityName": "上海", "monthlyRent": 18800.0, "area": 145.0, "orientation": "SOUTHEAST", "distanceMeters": 480, "coverUrl": "http://localhost:49000/alop-listings-public/t/100/listing/9002/cover-office.jpg", "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9003", "tenantId": 100, "resourceUnitId": 9003, "assetId": 101, "resourceCode": "SHOP-C103", "title": "梧桐里街区 · 1F 临街旺铺", "resourceType": "RETAIL_SHOP", "cityCode": "SHANGHAI", "cityName": "上海", "monthlyRent": 14500.0, "area": 86.0, "orientation": "SOUTH", "distanceMeters": 620, "coverUrl": "http://localhost:49000/alop-listings-public/t/100/listing/9003/cover-shop.jpg", "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9004", "tenantId": 100, "resourceUnitId": 9004, "assetId": 101, "resourceCode": "PARK-P208", "title": "云杉 B2 充电桩专属车位", "resourceType": "PARKING_SPACE", "cityCode": "SHANGHAI", "cityName": "上海", "monthlyRent": 680.0, "area": 15.0, "orientation": "NORTH", "distanceMeters": 150, "coverUrl": "http://localhost:49000/alop-listings-public/t/100/listing/9004/cover-parking.jpg", "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9005", "tenantId": 100, "resourceUnitId": 9005, "assetId": 101, "resourceCode": "APT-D405", "title": "静安青年公寓 · 阳光开间", "resourceType": "APARTMENT_UNIT", "cityCode": "SHANGHAI", "cityName": "上海", "monthlyRent": 3400.0, "area": 36.0, "orientation": "EAST", "distanceMeters": 420, "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9006", "tenantId": 100, "resourceUnitId": 9006, "assetId": 101, "resourceCode": "APT-E1602", "title": "云杉华府 · 南北通透两居", "resourceType": "APARTMENT_UNIT", "cityCode": "SHANGHAI", "cityName": "上海", "monthlyRent": 8600.0, "area": 96.0, "orientation": "NORTH_SOUTH", "distanceMeters": 850, "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9007", "tenantId": 100, "resourceUnitId": 9007, "assetId": 101, "resourceCode": "APT-F1108", "title": "苏河湾公寓 · 景观一居", "resourceType": "APARTMENT_UNIT", "cityCode": "SHANGHAI", "cityName": "上海", "monthlyRent": 6400.0, "area": 66.0, "orientation": "SOUTHEAST", "distanceMeters": 380, "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9008", "tenantId": 100, "resourceUnitId": 9008, "assetId": 101, "resourceCode": "APT-G903", "title": "云杉公馆 · 地铁口两居", "resourceType": "APARTMENT_UNIT", "cityCode": "SHANGHAI", "cityName": "上海", "monthlyRent": 7600.0, "area": 82.0, "orientation": "SOUTH", "distanceMeters": 520, "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9101", "tenantId": 100, "resourceUnitId": 9101, "assetId": 201, "resourceCode": "BJ-GM1806", "title": "国贸云杉公寓 · CBD 一居", "resourceType": "APARTMENT_UNIT", "cityCode": "BEIJING", "cityName": "北京", "monthlyRent": 6800.0, "area": 64.0, "orientation": "SOUTH", "distanceMeters": 320, "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9102", "tenantId": 100, "resourceUnitId": 9102, "assetId": 201, "resourceCode": "BJ-SJ601", "title": "双井公寓 · 温馨精装一居", "resourceType": "APARTMENT_UNIT", "cityCode": "BEIJING", "cityName": "北京", "monthlyRent": 5900.0, "area": 56.0, "orientation": "SOUTH", "distanceMeters": 380, "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9103", "tenantId": 100, "resourceUnitId": 9103, "assetId": 201, "resourceCode": "BJ-WJ902", "title": "望京国际大厦 · 16F 办公", "resourceType": "OFFICE_UNIT", "cityCode": "BEIJING", "cityName": "北京", "monthlyRent": 21600.0, "area": 168.0, "orientation": "SOUTHEAST", "distanceMeters": 460, "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9201", "tenantId": 100, "resourceUnitId": 9201, "assetId": 301, "resourceCode": "SZ-NS1205", "title": "南山科技园 · 精装公寓", "resourceType": "APARTMENT_UNIT", "cityCode": "SHENZHEN", "cityName": "深圳", "monthlyRent": 5600.0, "area": 52.0, "orientation": "SOUTH", "distanceMeters": 280, "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9202", "tenantId": 100, "resourceUnitId": 9202, "assetId": 301, "resourceCode": "SZ-FT2201", "title": "福田中心 · 南北通透两居", "resourceType": "APARTMENT_UNIT", "cityCode": "SHENZHEN", "cityName": "深圳", "monthlyRent": 9400.0, "area": 89.0, "orientation": "NORTH_SOUTH", "distanceMeters": 350, "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9301", "tenantId": 100, "resourceUnitId": 9301, "assetId": 401, "resourceCode": "HZ-QJ1508", "title": "钱江新城 · 轻奢一居", "resourceType": "APARTMENT_UNIT", "cityCode": "HANGZHOU", "cityName": "杭州", "monthlyRent": 4900.0, "area": 62.0, "orientation": "SOUTH", "distanceMeters": 360, "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9302", "tenantId": 100, "resourceUnitId": 9302, "assetId": 401, "resourceCode": "HZ-WL806", "title": "未来科技城 · 创客 Loft", "resourceType": "APARTMENT_UNIT", "cityCode": "HANGZHOU", "cityName": "杭州", "monthlyRent": 3800.0, "area": 48.0, "orientation": "SOUTHEAST", "distanceMeters": 420, "status": "PUBLISHED", "sourceVersion": 1},
    {"id": "100:9401", "tenantId": 100, "resourceUnitId": 9401, "assetId": 501, "resourceCode": "CD-JR1002", "title": "金融城 · 品质套二公寓", "resourceType": "APARTMENT_UNIT", "cityCode": "CHENGDU", "cityName": "成都", "monthlyRent": 3600.0, "area": 84.0, "orientation": "SOUTH", "distanceMeters": 310, "status": "PUBLISHED", "sourceVersion": 1},
]


def es_req(method: str, path: str, body: dict | None = None) -> tuple[int, str]:
    data = json.dumps(body, ensure_ascii=False).encode("utf-8") if body is not None else None
    req = urllib.request.Request(
        f"{ES_URL}{path}",
        data=data,
        method=method,
        headers={"Content-Type": "application/json"} if data else {},
    )
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            return resp.status, resp.read().decode("utf-8")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", errors="replace")


def seed_mysql() -> None:
    print("[SEED] Executing idempotent demo SQL in MySQL...")
    proc = subprocess.run(
        [
            "docker", "exec", "-i", MYSQL_CONTAINER,
            "mysql", f"-u{MYSQL_USER}", f"-p{MYSQL_PASS}", "--default-character-set=utf8mb4",
        ],
        input=DEMO_SQL.encode("utf-8"),
        capture_output=True,
    )
    if proc.returncode != 0:
        print(proc.stderr.decode("utf-8", errors="replace"), file=sys.stderr)
        raise SystemExit(proc.returncode)
    print("[SEED] MySQL demo data inserted successfully across 10 schemas.")


def seed_elasticsearch() -> None:
    print(f"[SEED] Creating/updating Elasticsearch index '{ES_INDEX}'...")
    mapping = {
        "mappings": {
            "properties": {
                "tenantId": {"type": "long"},
                "resourceUnitId": {"type": "long"},
                "assetId": {"type": "long"},
                "resourceCode": {"type": "keyword"},
                "title": {"type": "text"},
                "resourceType": {"type": "keyword"},
                "cityCode": {"type": "keyword"},
                "cityName": {"type": "keyword"},
                "monthlyRent": {"type": "double"},
                "area": {"type": "double"},
                "orientation": {"type": "keyword"},
                "distanceMeters": {"type": "integer"},
                "status": {"type": "keyword"},
                "sourceVersion": {"type": "long"},
            }
        }
    }
    code, resp = es_req("PUT", f"/{ES_INDEX}", mapping)
    if code not in (200, 201, 400):
        raise SystemExit(f"ES create index failed: HTTP {code}: {resp}")
    for doc in ES_LISTINGS:
        doc_id = doc["id"]
        c, r = es_req("PUT", f"/{ES_INDEX}/_doc/{doc_id}?version=1&version_type=external_gte", doc)
        if c not in (200, 201, 409):
            raise SystemExit(f"ES index doc {doc_id} failed: HTTP {c}: {r}")
    es_req("POST", f"/{ES_INDEX}/_refresh")
    print(f"[SEED] Indexed {len(ES_LISTINGS)} published listings into ES '{ES_INDEX}'.")


def _s3_signed_request(
    method: str,
    path: str,
    query: str = "",
    body: bytes = b"",
    content_type: str = "",
) -> tuple[int, str]:
    """Minimal zero-dependency AWS SigV4 S3 request for local RustFS seeding."""
    parsed = urllib.parse.urlparse(RUSTFS_ENDPOINT)
    host = parsed.netloc
    now = datetime.datetime.now(datetime.timezone.utc)
    amz_date = now.strftime("%Y%m%dT%H%M%SZ")
    date_stamp = now.strftime("%Y%m%d")
    region = "us-east-1"
    service = "s3"
    payload_hash = hashlib.sha256(body).hexdigest()

    headers: dict[str, str] = {
        "host": host,
        "x-amz-content-sha256": payload_hash,
        "x-amz-date": amz_date,
    }
    if content_type:
        headers["content-type"] = content_type

    sorted_keys = sorted(headers.keys())
    canonical_headers = "".join(f"{k}:{headers[k]}\n" for k in sorted_keys)
    signed_headers = ";".join(sorted_keys)
    canonical_request = "\n".join([
        method,
        path,
        query,
        canonical_headers,
        signed_headers,
        payload_hash,
    ])
    credential_scope = f"{date_stamp}/{region}/{service}/aws4_request"
    string_to_sign = "\n".join([
        "AWS4-HMAC-SHA256",
        amz_date,
        credential_scope,
        hashlib.sha256(canonical_request.encode("utf-8")).hexdigest(),
    ])

    def _sign(key: bytes, msg: str) -> bytes:
        return hmac.new(key, msg.encode("utf-8"), hashlib.sha256).digest()

    k_date = _sign(("AWS4" + RUSTFS_SECRET_KEY).encode("utf-8"), date_stamp)
    k_region = _sign(k_date, region)
    k_service = _sign(k_region, service)
    k_signing = _sign(k_service, "aws4_request")
    signature = hmac.new(k_signing, string_to_sign.encode("utf-8"), hashlib.sha256).hexdigest()

    auth = (
        f"AWS4-HMAC-SHA256 Credential={RUSTFS_ACCESS_KEY}/{credential_scope}, "
        f"SignedHeaders={signed_headers}, Signature={signature}"
    )
    req_headers = {
        "Authorization": auth,
        "x-amz-content-sha256": payload_hash,
        "x-amz-date": amz_date,
    }
    if content_type:
        req_headers["Content-Type"] = content_type
    url = f"{RUSTFS_ENDPOINT.rstrip('/')}{path}" + (f"?{query}" if query else "")
    req = urllib.request.Request(url, data=body if method in ("PUT", "POST") else None, method=method, headers=req_headers)
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            return resp.status, resp.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", errors="replace")


def seed_rustfs_public_media() -> None:
    """Idempotently create public bucket and upload real-estate cover JPEGs into RustFS."""
    img_dir = ROOT / "alop-miniapp" / "src" / "static" / "images"
    if not img_dir.is_dir():
        print("[SEED] Skipping RustFS media upload: static images dir not found.")
        return

    print(f"[SEED] Provisioning RustFS public bucket '{RUSTFS_PUBLIC_BUCKET}' and private bucket 'alop-assets'...")
    c_bkt, r_bkt = _s3_signed_request("PUT", f"/{RUSTFS_PUBLIC_BUCKET}")
    if c_bkt not in (200, 204, 409):
        print(f"[WARN] RustFS bucket create returned HTTP {c_bkt}: {r_bkt[:160]}")
        return
    # Private bucket for alop-file presigned uploads/downloads (no anonymous read policy)
    _s3_signed_request("PUT", "/alop-assets")

    policy = json.dumps({
        "Version": "2012-10-17",
        "Statement": [{
            "Effect": "Allow",
            "Principal": {"AWS": ["*"]},
            "Action": ["s3:GetObject"],
            "Resource": [f"arn:aws:s3:::{RUSTFS_PUBLIC_BUCKET}/*"],
        }],
    }).encode("utf-8")
    _s3_signed_request("PUT", f"/{RUSTFS_PUBLIC_BUCKET}", query="policy=", body=policy, content_type="application/json")

    uploads = [
        ("t/100/listing/9001/cover-loft.jpg",    img_dir / "miniapp-hero-loft.jpg"),
        ("t/100/listing/9001/living-apt.jpg",    img_dir / "listing-apartment.jpg"),
        ("t/100/listing/9001/office-ref.jpg",    img_dir / "listing-office.jpg"),
        ("t/100/listing/9002/cover-office.jpg",  img_dir / "listing-office.jpg"),
        ("t/100/listing/9003/cover-shop.jpg",    img_dir / "listing-shop.jpg"),
        ("t/100/listing/9004/cover-parking.jpg", img_dir / "listing-parking.jpg"),
    ]
    uploaded = 0
    for key, local_path in uploads:
        if not local_path.is_file():
            continue
        c_put, _ = _s3_signed_request(
            "PUT",
            f"/{RUSTFS_PUBLIC_BUCKET}/{key}",
            body=local_path.read_bytes(),
            content_type="image/jpeg",
        )
        if c_put in (200, 201, 204):
            uploaded += 1
    print(f"[SEED] Uploaded {uploaded}/{len(uploads)} listing photos to RustFS '{RUSTFS_PUBLIC_BUCKET}'.")


def main() -> int:
    seed_mysql()
    seed_elasticsearch()
    seed_rustfs_public_media()
    print("[DONE] All demo data seeded cleanly.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
