import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

export const ROOT = path.resolve(fileURLToPath(new URL('../../', import.meta.url)));
const layout=JSON.parse(fs.readFileSync(path.join(ROOT,'config/services.json'),'utf8'));
if(layout.length!==9 || new Set(layout.map(s=>s.name)).size!==9 || layout.some((s,i)=>!/^[a-z]+$/.test(s.name)||s.port!==8080+i))throw Error('Invalid service registry');
export const NAMES = layout.map(s=>s.name);
export const START_ORDER = [...layout].sort((a,b)=>a.startOrder-b.startOrder).map(s=>s.name);
export const sha = bytes => crypto.createHash('sha256').update(bytes).digest('hex');
export const fileHash = file => sha(fs.readFileSync(file));
export const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
export const samePath = (a, b) => path.resolve(a).toLowerCase() === path.resolve(b).toLowerCase();
export const exists = file => fs.existsSync(file);
export function readJson(file, fallback) { return exists(file) ? JSON.parse(fs.readFileSync(file, 'utf8').replace(/^\uFEFF/, '')) : fallback; }
export function atomicJson(file, value) {
  const temp = file + '.' + crypto.randomUUID() + '.tmp';
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(temp, JSON.stringify(value, null, 2));
  try { fs.renameSync(temp, file); } finally { if (exists(temp)) fs.unlinkSync(temp); }
}
export function inside(parent, target) {
  const relative = path.relative(path.resolve(parent), path.resolve(target));
  return relative !== '' && !relative.startsWith('..' + path.sep) && relative !== '..' && !path.isAbsolute(relative);
}
export function serviceEnvironmentFile(dir,config,name){
  const selected=config.serviceEnvironments?.[name];
  if(!selected)return path.join(dir,'environment.private.json');
  if(typeof selected.file!=='string'||!/^[a-f0-9]{64}$/.test(selected.sha256||''))throw Error('Invalid frozen service environment: '+name);
  const file=path.resolve(dir,selected.file);
  if(!inside(dir,file)||!inside(fs.realpathSync(dir),fs.realpathSync(file))||fileHash(file)!==selected.sha256)throw Error('Frozen service environment changed: '+name);
  return file;
}
export function parseEnv(text) {
  const values = {};
  for (const [index, line] of text.replace(/^\uFEFF/, '').split(/\r?\n/).entries()) {
    const item = line.trim();
    if (!item || item.startsWith('#')) continue;
    const match = item.match(/^([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$/);
    if (!match) throw Error(`Invalid dotenv assignment on line ${index + 1}`);
    // Matches the repository bootRun/rollout convention: no shell evaluation.
    values[match[1]] = match[2].trim();
  }
  if ([values.SPRING_PROFILES_ACTIVE, values.SPRING_PROFILES_INCLUDE].some(v => (v || '').split(',').some(p => ['prod','production','staging'].includes(p.trim().toLowerCase())))) {
    throw Error('This manager is dev-only; strict profiles are not accepted');
  }
  return values;
}
export function ownedDirectory(value, portBase = 8080) {
  const selection = value ? null : readJson(path.join(ROOT,'.local-runtime/active-dev-services.json'));
  if(selection){
    if(selection.schema!==1 || !samePath(selection.root,ROOT) || !selection.directory || !inside(path.join(ROOT,'.local-runtime'),path.resolve(ROOT,selection.directory)))throw Error('Invalid active service-manager selection');
    value=selection.directory;
  }
  const dir = path.resolve(ROOT, value || '.local-runtime/dev-services');
  const boundary = path.join(ROOT, '.local-runtime');
  if (!inside(boundary, dir)) throw Error('State directory must be a dedicated child of .local-runtime');
  fs.mkdirSync(dir, { recursive: true });
  // Resolve symlinks/junctions before accepting a directory for managed writes.
  if (!inside(fs.realpathSync(boundary), fs.realpathSync(dir))) throw Error('State directory escapes workspace through a link');
  const ownerFile = path.join(dir, 'owner.json');
  let owner = readJson(ownerFile);
  if (!owner) {
    if (fs.readdirSync(dir).length) throw Error('Refusing to use a nonempty directory without a manager owner marker');
    owner = { schema: 1, root: ROOT, id: crypto.randomUUID(), portBase };
    atomicJson(ownerFile, owner);
  }
  if (owner.schema !== 1 || !samePath(owner.root, ROOT) || !Number.isInteger(owner.portBase) || owner.portBase < 1024 || owner.portBase > 64990) throw Error('Invalid manager owner marker');
  if(selection && (selection.owner!==owner.id || owner.portBase!==portBase))throw Error('Active manager identity/port mapping changed');
  if(exists(path.join(dir,'retired.json')))throw Error('This service-manager directory was retired after a verified database migration; use the active manager');
  for (const name of ['requests', 'responses', 'releases', 'logs']) fs.mkdirSync(path.join(dir, name), { recursive: true });
  return { dir, owner };
}
export function windows(action, request) {
  if (['launch','stop'].includes(action)) {
    // A Windows child may inherit pipe handles even when its stdio is redirected.
    // File-backed RPC lets the helper exit without waiting for the JVM's EOF.
    const folder=path.join(ROOT,'.local-runtime/dev-services-transport');fs.mkdirSync(folder,{recursive:true});
    const prefix=path.join(folder,crypto.randomUUID()),input=prefix+'.request.json',reply=prefix+'.reply.json',errorFile=prefix+'.stderr.log';
    atomicJson(input,request);const errorFd=fs.openSync(errorFile,'a');
    let failed=false;
    try {
      const result=spawnSync('pwsh',['-NoProfile','-File',path.join(ROOT,'scripts/dev-services/windows.ps1'),action,'-RequestFile',input,'-ReplyFile',reply],{stdio:['ignore','ignore',errorFd],windowsHide:true,timeout:action==='stop'?30000:20000});
      if(result.error || result.status!==0 || !exists(reply)){failed=true;throw Error(`Windows helper ${action} failed; inspect private helper log ${errorFile}`);}
      return readJson(reply);
    } finally {
      fs.closeSync(errorFd);
      for(const file of [input,reply,...(failed?[]:[errorFile])])if(exists(file)){try{fs.unlinkSync(file);}catch{/* An inherited read handle may close shortly after startup. */}}
    }
  }
  const result = spawnSync('pwsh', ['-NoProfile', '-File', path.join(ROOT, 'scripts/dev-services/windows.ps1'), action], {
    input: JSON.stringify(request), encoding: 'utf8', windowsHide: true, maxBuffer: 2 * 1024 * 1024, timeout: action === 'stop' ? 30000 : 20000,
  });
  if (result.error || result.status !== 0) throw Error(`Windows helper ${action} failed; process identity/permissions must be checked`);
  return JSON.parse(result.stdout.replace(/^\uFEFF/, '').trim());
}
export function sameProcess(expected, actual) {
  return !!actual && expected.pid === actual.pid && expected.created === actual.created
    && samePath(expected.executable || expected.java, actual.executable)
    && expected.commandHash.toLowerCase() === actual.commandHash.toLowerCase();
}
export function targets(service) {
  if (service === 'all') return [...START_ORDER];
  if (!NAMES.includes(service)) throw Error('Unknown service');
  return [service];
}
export function initialState(owner) {
  return { schema: 1, instance: owner.id, config: null, latestRelease: null, manager: null, operation: null,
    services: Object.fromEntries(NAMES.map((name, index) => [name, { name, port: owner.portBase + index,
      desired: 'stopped', status: 'stopped', health: 'unknown', process: null, currentRelease: null,
      previousRelease: null, restartCount: 0, failures: [], nextStartAt: 0, unreachable: 0 }])) };
}
export function validateState(state, owner) {
  if (!state || state.schema !== 1 || state.instance !== owner.id) throw Error('Invalid service state; do not delete it to bypass identity checks');
  // Expand an owned seven-service state without changing any existing process,
  // release, desired state, private environment or original port mapping.
  if(state.services && !state.services.inventory && !state.services.payment && Object.keys(state.services).length===7){
    const added=initialState(owner).services;
    state.services.inventory=added.inventory;state.services.payment=added.payment;
  }
  for (const [index, name] of NAMES.entries()) {
    const item = state.services?.[name];
    if (!item || item.name !== name || item.port !== owner.portBase + index || !['running', 'stopped'].includes(item.desired)) throw Error('Service state does not match fixed port/name mapping');
  }
  return state;
}
export function releaseManifest(dir, id, names = NAMES) {
  if (!/^[a-zA-Z0-9_-]{1,100}$/.test(id || '')) throw Error('Invalid release ID');
  const folder = path.join(dir, 'releases', id);
  const release = readJson(path.join(folder, 'release.json'));
  if (!release || release.id !== id) throw Error('Release manifest missing');
  for (const name of names) {
    const file = path.join(folder, name + '-service.jar');
    if (release.files?.[name]?.sha256 !== fileHash(file)) throw Error('Release JAR was modified: ' + name);
  }
  return { ...release, folder };
}
export function compatible(current, candidate, names) {
  for (const name of names) if (current.files[name].migrationsHash !== candidate.files[name].migrationsHash) {
    throw Error('Database migration signature differs for ' + name + '; code-only deployment/rollback refused. Use a separate reviewed migration plan.');
  }
}
export function importRelease(dir, inputDirectory) {
  const files = NAMES.map(name => {
    const choices = inputDirectory
      ? [path.join(path.resolve(ROOT, inputDirectory), name + '-service.jar'), path.join(path.resolve(ROOT, inputDirectory), name + '-service-0.1.0-SNAPSHOT.jar')]
      : [path.join(ROOT, name + '-service/build/libs/' + name + '-service-0.1.0-SNAPSHOT.jar')];
    const found = choices.filter(exists);
    if (!found.length) throw Error('Build or supply the JAR for ' + name + ' first');
    if (found.length > 1 && fileHash(found[0]) !== fileHash(found[1])) throw Error('Ambiguous JAR source for ' + name);
    return { name, main: name[0].toUpperCase() + name.slice(1) + 'Application', path: found[0], sha256: fileHash(found[0]) };
  });
  const inspected = windows('inspect-jars', { files });
  const bundle = sha(files.map(item => item.name + ':' + item.sha256).join('\n'));
  const id = 'r' + new Date().toISOString().replace(/[-:.TZ]/g, '') + '-' + bundle.slice(0, 12);
  const folder = path.join(dir, 'releases', id);
  fs.mkdirSync(folder);
  const manifest = { schema: 1, id, bundle, createdAt: new Date().toISOString(), files: {} };
  for (const item of files) {
    const destination = path.join(folder, item.name + '-service.jar');
    fs.copyFileSync(item.path, destination, fs.constants.COPYFILE_EXCL);
    if (fileHash(destination) !== item.sha256) throw Error('Release copy changed during snapshot');
    const info = inspected.find(info => info.name === item.name);
    if (!info) throw Error('Migration inspection missing');
    manifest.files[item.name] = { sha256: item.sha256, migrationsHash: info.migrationsHash, migrations: info.migrations };
  }
  atomicJson(path.join(folder, 'release.json'), manifest);
  return manifest;
}
export async function health(port) {
  try {
    const response = await fetch(`http://127.0.0.1:${port}/actuator/health`, { signal: AbortSignal.timeout(1500) });
    if (!response.ok) return 'degraded';
    const value = await response.json();
    return value.status === 'UP' ? 'UP' : 'degraded';
  } catch { return 'unreachable'; }
}
export function failurePolicy(failures, now = Date.now()) {
  const recent = failures.filter(time => now - time < 300000).concat(now);
  return { failures: recent, blocked: recent.length >= 5, nextStartAt: now + Math.min(30000, 1000 * 2 ** (recent.length - 1)) };
}
export function rotateFile(file, maximum = 5 * 1024 * 1024, keep = 3) {
  if (!exists(file) || fs.statSync(file).size < maximum) return;
  // Only fixed filenames inside the manager-owned log directory are passed.
  if (exists(file + '.' + keep)) fs.unlinkSync(file + '.' + keep);
  for (let index = keep - 1; index >= 1; index--) if (exists(file + '.' + index)) fs.renameSync(file + '.' + index, file + '.' + (index + 1));
  fs.copyFileSync(file, file + '.1');
  fs.truncateSync(file, 0); // Preserve the JVM's inherited append handle.
}
export function tail(file, count = 80) {
  if (!exists(file)) return '';
  const descriptor = fs.openSync(file, 'r');
  try {
    const size = fs.fstatSync(descriptor).size, length = Math.min(size, 1024 * 1024), buffer = Buffer.alloc(length);
    fs.readSync(descriptor, buffer, 0, length, size - length);
    return buffer.toString('utf8').split(/\r?\n/).slice(-(count + 1)).join('\n');
  } finally { fs.closeSync(descriptor); }
}
