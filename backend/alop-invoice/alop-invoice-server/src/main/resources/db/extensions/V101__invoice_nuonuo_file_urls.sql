-- Extension DDL outside frozen spec/alop-v7.0/ storing official e-invoice provider file URLs
-- returned by Nuonuo Open Platform (nuonuo.OpeMplatform.queryInvoiceResult / webhook callback):
-- pdfUrl, ofdUrl, xmlUrl, imgUrls with sync timestamp for expiration refresh.
CREATE TABLE IF NOT EXISTS invoice_provider_file (
  id BIGINT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  invoice_id BIGINT NOT NULL,
  provider VARCHAR(32) NOT NULL,
  provider_serial_no VARCHAR(128) NULL,
  pdf_url VARCHAR(1024) NULL,
  ofd_url VARCHAR(1024) NULL,
  xml_url VARCHAR(1024) NULL,
  img_urls VARCHAR(2048) NULL,
  url_source VARCHAR(32) NOT NULL DEFAULT 'QUERY_API',
  synced_at DATETIME(3) NOT NULL,
  expires_at DATETIME(3) NULL,
  version INT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_inv_provider_file (tenant_id, invoice_id),
  KEY idx_inv_provider_serial (tenant_id, provider_serial_no)
);
