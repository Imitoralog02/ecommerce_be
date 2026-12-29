import nodemailer from 'nodemailer';

const loopback = host => ['127.0.0.1', '::1', 'localhost'].includes(host);
const address = value => typeof value === 'string' && value.length <= 254 &&
  /^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?\.[A-Za-z]{2,}$/.test(value);

export function validateMail(config, testMode = false) {
  if (!config || !address(config.from) || !address(config.to)) throw Error('SMTP_ADDRESS_INVALID');
  if (!testMode && [config.from, config.to].some(a => /\.(invalid|test|example)$/i.test(a))) throw Error('SMTP_REAL_RECIPIENT_REQUIRED');
  if (typeof config.host !== 'string' || (config.host !== '::1' && !/^[A-Za-z0-9][A-Za-z0-9.:-]{0,252}$/.test(config.host))) throw Error('SMTP_HOST_INVALID');
  if (!Number.isInteger(config.port) || config.port < 1 || config.port > 65535 || typeof config.secure !== 'boolean') throw Error('SMTP_PORT_TLS_INVALID');
  if (testMode ? !loopback(config.host) : loopback(config.host)) throw Error('SMTP_HOST_SCOPE_INVALID');
  if (!testMode && (!config.user || !config.password)) throw Error('SMTP_AUTH_REQUIRED');
  if (config.user && (typeof config.user !== 'string' || /[\r\n\x00]/.test(config.user))) throw Error('SMTP_USER_INVALID');
  return config;
}

export async function sendNotice(config, notice, { testMode = false } = {}) {
  validateMail(config, testMode);
  if (!notice || !/^[a-f0-9]{32}$/.test(notice.id) || !/^[A-Z_]{2,40}$/.test(notice.code) ||
      !/^[a-f0-9]{12}$/.test(notice.owner) || !Number.isFinite(Date.parse(notice.at))) throw Error('SMTP_NOTICE_INVALID');
  const transporter = nodemailer.createTransport({
    host: config.host, port: config.port, secure: config.secure,
    requireTLS: !testMode && !config.secure,
    auth: config.user ? { user: config.user, pass: config.password } : undefined,
    connectionTimeout: 10000, greetingTimeout: 10000, socketTimeout: 15000,
    tls: { rejectUnauthorized: true, minVersion: 'TLSv1.2' },
    disableFileAccess: true, disableUrlAccess: true, logger: false, debug: false,
  });
  try {
    const result = await transporter.sendMail({
      from: { address: config.from }, to: [{ address: config.to }],
      messageId: `<${notice.id}@neora-backup.local>`,
      subject: `[NÉORA backup] ${notice.code}`,
      text: `NÉORA backup\nEvent: ${notice.code}\nUTC: ${new Date(notice.at).toISOString()}\nOwner: ${notice.owner}\n` +
        'Inspect backup.ps1 -Action Status on the backup host. No database contents or secrets are attached.\n',
      disableFileAccess: true, disableUrlAccess: true,
    });
    if (result.rejected?.length || !result.accepted?.some(a => String(a).toLowerCase() === config.to.toLowerCase())) throw Error('SMTP_RECIPIENT_NOT_ACCEPTED');
    return { accepted: true, messageId: result.messageId };
  } catch (error) {
    // Provider responses can contain addresses, signed URLs or credentials.
    // Return only an allowlisted category, never the original exception text.
    const allowed = new Set(['EAUTH', 'ECONNECTION', 'ETIMEDOUT', 'ESOCKET', 'EENVELOPE', 'EMESSAGE']);
    throw Error(allowed.has(error.code) ? `SMTP_${error.code}` : 'SMTP_SEND_FAILED');
  } finally { transporter.close(); }
}
