import { sendNotice } from './smtp.mjs';
let input = '';
try {
  for await (const chunk of process.stdin) {
    input += chunk;
    if (input.length > 32768) throw Error('SMTP_INPUT_INVALID');
  }
  const payload = JSON.parse(input);
  const result = await sendNotice(payload.config, payload.notice, { testMode: payload.testMode === true });
  process.stdout.write(JSON.stringify(result));
} catch (error) {
  const code = /^SMTP_[A-Z_]+$/.test(error.message) ? error.message : 'SMTP_INPUT_INVALID';
  process.stdout.write(JSON.stringify({ accepted: false, code }));
  process.exitCode = 1;
}
