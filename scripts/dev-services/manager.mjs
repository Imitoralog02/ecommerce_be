import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { ROOT, NAMES, START_ORDER, sha, fileHash, exists, readJson, atomicJson, inside, parseEnv,
  ownedDirectory, windows, sameProcess, targets, initialState, validateState,
  releaseManifest, compatible, importRelease, health, failurePolicy, rotateFile, tail, sleep, samePath, serviceEnvironmentFile } from './core.mjs';

const SCRIPT = fileURLToPath(import.meta.url);
const stateFile = dir => path.join(dir, 'state.json');
const pidAlive = pid => { try { process.kill(pid, 0); return true; } catch { return false; } };
function argumentsFrom(argv) {
  const options = { action: argv[0] || 'status', service: 'all', 'port-base': '8080', tail: '80', stream: 'app' };
  const values = new Set(['service', 'state', 'release-directory', 'release-id', 'adopt-manifest', 'env-file', 'port-base', 'tail', 'stream']);
  for (let index = 1; index < argv.length; index++) {
    const name = argv[index].replace(/^--/, '');
    if (['json', 'follow'].includes(name)) options[name] = true;
    else if (values.has(name) && argv[index + 1] !== undefined) options[name] = argv[++index];
    else throw Error('Unknown or incomplete manager argument');
  }
  if (!['daemon', 'start', 'stop', 'status', 'restart', 'rollback', 'logs', 'release', 'adopt', 'shutdown'].includes(options.action)) throw Error('Unknown action');
  targets(options.service);
  if (!Number.isInteger(Number(options['port-base'])) || Number(options['port-base']) < 1024 || Number(options['port-base']) > 64990) throw Error('Invalid port base');
  if (!Number.isInteger(Number(options.tail)) || Number(options.tail) < 1 || Number(options.tail) > 2000) throw Error('Invalid tail bound');
  if (!['app', 'stderr', 'events'].includes(options.stream)) throw Error('Unknown log stream');
  return options;
}
function inventory(state, extra = []) {
  return windows('inventory', { pids: state ? NAMES.map(name => state.services[name].process?.pid).filter(Boolean).concat(extra) : extra,
    ports: state ? NAMES.map(name => state.services[name].port) : [] });
}
function ownedProcess(item, view) {
  const actual = view.processes.find(p => p.pid === item.process?.pid);
  if (!actual) return null;
  if (!sameProcess(item.process, actual) || !actual.jar || !samePath(actual.jar, item.process.jar)) throw Error('Identity mismatch for ' + item.name + '; foreign processes will not be stopped');
  return actual;
}
class Supervisor {
  constructor(dir, owner) {
    this.dir = dir; this.owner = owner;
    this.state = validateState(readJson(stateFile(dir), initialState(owner)), owner);
    this.closing = false; this.lastMonitor = 0;
  }
  save() { this.state.updatedAt = new Date().toISOString(); atomicJson(stateFile(this.dir), this.state); }
  event(kind, service, detail = {}) {
    const file = path.join(this.dir, 'logs/events.log');
    try { rotateFile(file, 1024 * 1024, 5); fs.appendFileSync(file, JSON.stringify({ at: new Date().toISOString(), kind, service, ...detail }) + '\n'); }
    catch { this.state.logWarning = 'Manager event log unavailable'; }
  }
  configure(java) {
    if (!this.state.config) {
      const source = path.resolve(ROOT, this.requestEnvFile || '.env');
      if (!exists(source)) throw Error('Create the development .env before starting services');
      const values = parseEnv(fs.readFileSync(source, 'utf8'));
      const executable = java || path.join(process.env.JAVA_HOME || '', 'bin/java.exe');
      if (!path.isAbsolute(executable) || !exists(executable)) throw Error('JAVA_HOME must select the JDK 21 installation');
      const snapshot = path.join(this.dir, 'environment.private.json');
      atomicJson(snapshot, values);
      this.state.config = { java: executable, sourceEnvFile: source, sourceEnvHash: fileHash(source), snapshotHash: fileHash(snapshot) };
      this.save();
    }
    const snapshot = path.join(this.dir, 'environment.private.json');
    if (fileHash(snapshot) !== this.state.config.snapshotHash) throw Error('Frozen environment snapshot changed; refusing to mix secrets');
    for(const name of NAMES)serviceEnvironmentFile(this.dir,this.state.config,name);
    return readJson(snapshot);
  }
  release(id, names = NAMES) { return releaseManifest(this.dir, id, names); }
  async adopt(options) {
    if (!options['adopt-manifest']) throw Error('adopt requires -AdoptManifest with verified process identities');
    if (NAMES.some(name => this.state.services[name].process || this.state.services[name].desired === 'running')) throw Error('Manager already has processes; adoption is only for its first generation');
    const entries = readJson(path.resolve(ROOT, options['adopt-manifest']));
    if (!Array.isArray(entries) || entries.length !== NAMES.length) throw Error('Adoption manifest must identify all configured JAR processes');
    const view = windows('inventory', { pids: entries.map(item => item.pid), ports: NAMES.map((_, index) => this.owner.portBase + index) });
    const sourceFolder = options['release-directory'];
    if (!sourceFolder) throw Error('Adoption requires -ReleaseDirectory for an immutable snapshot');
    let java;
    for (const name of NAMES) {
      const entry = entries.find(item => item.name === name), item = this.state.services[name];
      if (!entry || entry.port !== item.port || !entry.jar || !inside(ROOT, path.resolve(entry.jar))) throw Error('Unexpected adoption service/port/path');
      const actual = view.processes.find(p => p.pid === entry.pid), owners = view.ports[item.port] || [];
      if (!sameProcess(entry, actual) || !actual.jar || !samePath(entry.jar, actual.jar) || owners.length !== 1 || owners[0] !== entry.pid) throw Error('Adoption identity mismatch: ' + name);
      if (fileHash(entry.jar) !== entry.jarHash.toLowerCase()) throw Error('Adoption JAR changed: ' + name);
      if (java && !samePath(java, actual.executable)) throw Error('Services use different Java installations');
      java = actual.executable;
      if (await health(item.port) !== 'UP') throw Error('Adoption requires healthy existing services');
    }
    const release = importRelease(this.dir, sourceFolder);
    this.configure(java);
    for (const name of NAMES) {
      const entry = entries.find(item => item.name === name), item = this.state.services[name];
      if (release.files[name].sha256 !== fileHash(entry.jar)) throw Error('Release source does not match adopted process');
      item.process = view.processes.find(p => p.pid === entry.pid);
      item.desired = 'running'; item.status = 'running'; item.health = 'UP'; item.currentRelease = release.id;
      // Use only explicitly recorded existing log paths; optional for adoption.
      item.logFile = entry.logFile || null;
    }
    this.state.latestRelease = release.id; this.save(); this.event('adopted', 'all', { release: release.id });
    return { message: 'Configured processes adopted without restart', release: release.id };
  }
  preflight(names, releaseIds) {
    const view = inventory(this.state);
    for (const name of names) {
      const item = this.state.services[name], actual = ownedProcess(item, view), owners = view.ports[item.port] || [];
      if (owners.some(pid => pid !== actual?.pid)) throw Error('Port occupied by an unowned process: ' + item.port);
      const candidate = this.release(releaseIds[name], [name]);
      if (item.currentRelease) compatible(this.release(item.currentRelease, [name]), candidate, [name]);
    }
    this.configure();
    return view;
  }
  async stopOne(item) {
    item.desired = 'stopped'; item.status = 'stopping'; this.save();
    if (item.process) {
      const result = windows('stop', { process: item.process });
      this.event('stopped', item.name, { graceful: !!result.graceful, alreadyExited: !!result.alreadyExited });
    }
    item.process = null; item.status = 'stopped'; item.health = 'unknown'; item.unreachable = 0; this.save();
  }
  async launch(item, releaseId, automatic = false) {
    const release = this.release(releaseId, [item.name]), values = this.configure();
    const view = windows('inventory', { pids: [], ports: [item.port] });
    if ((view.ports[item.port] || []).length) throw Error('Refusing to launch into an occupied port');
    const folder = path.join(this.dir, 'logs', item.name); fs.mkdirSync(folder, { recursive: true });
    const appLog = path.join(folder, 'app.log'), stderr = path.join(folder, 'stderr.log'), stdout=path.join(folder,'native.log');
    rotateFile(stderr,1); rotateFile(stdout,1);
    const jar = path.join(release.folder, item.name + '-service.jar');
    const launchId = crypto.randomUUID();
    const args = [`-Dneora.dev.manager=${this.owner.id}`, `-Dneora.dev.launch=${launchId}`, `-XX:ErrorFile=${path.join(folder, 'hs_err_pid%p.log')}`,
      '-jar', jar, `--server.port=${item.port}`, '--spring.profiles.active=dev', '--app.promotion.seed-demo=false',
      '--app.catalog.seed-demo=false', '--app.flash-sale.seed-demo=false', '--app.inventory.demo-seed-quantity=0',
      `--app.http.trusted-proxies=${item.name === 'auth' ? '127.0.0.1,::1' : ''}`, '--app.http.rate-limit.enabled=true',
      '--spring.lifecycle.timeout-per-shutdown-phase=10s', `--logging.file.name=${appLog}`,
      `--logging.logback.rollingpolicy.file-name-pattern=${path.join(folder, 'app.%d{yyyy-MM-dd}.%i.log.gz')}`,
      '--logging.logback.rollingpolicy.max-file-size=5MB', '--logging.logback.rollingpolicy.max-history=5',
      '--logging.logback.rollingpolicy.total-size-cap=30MB', '--logging.logback.rollingpolicy.clean-history-on-start=true'];
    item.desired = 'running'; item.status = 'starting'; item.health = 'unknown'; item.logFile = appLog; item.errorLog = stderr;
    item.nextStartAt = 0; item.unreachable = 0; item.nativeLog=stdout;
    item.pendingLaunch={id:launchId,jar,release:releaseId};this.save();
    let metadata;
    const environmentFile=serviceEnvironmentFile(this.dir,this.state.config,item.name);
    try { metadata = windows('launch', { executable: this.state.config.java, arguments: args, environmentFile, cwd: ROOT, stderr,stdout }); }
    catch(error){
      const found=windows('find-launch',{launchId});
      for(const process of found){if(process.jar && samePath(process.jar,jar) && samePath(process.executable,this.state.config.java))windows('stop',{process});}
      item.pendingLaunch=null;this.save();throw error;
    }
    if (!metadata.jar || !samePath(metadata.jar, jar)) throw Error('JVM launch identity differs from the selected artifact');
    item.process = metadata; item.pendingLaunch=null;item.startedAt = Date.now(); this.save();
    this.event('launched', item.name, { pid: metadata.pid, release: releaseId, automatic });
    const until = Date.now() + 60000;
    while (Date.now() < until) {
      if (!pidAlive(metadata.pid)) throw Error('JVM exited during startup: ' + item.name);
      const status = await health(item.port);
      if (status === 'UP') {
        const check = windows('inventory', { pids: [metadata.pid], ports: [item.port] });
        if (!sameProcess(metadata, check.processes.find(p => p.pid === metadata.pid)) || (check.ports[item.port] || []).length !== 1 || check.ports[item.port][0] !== metadata.pid) throw Error('Health endpoint belongs to another process');
        item.status = 'running'; item.health = 'UP'; item.lastError = null; this.save(); return;
      }
      await sleep(300);
    }
    throw Error('Startup health timeout: ' + item.name);
  }
  async change(action, service, requestedRelease) {
    const names = targets(service), releases = {};
    for (const name of names) {
      const item = this.state.services[name];
      releases[name] = action === 'rollback' ? (requestedRelease || item.previousRelease) : (requestedRelease || item.currentRelease || this.state.latestRelease);
      if (!releases[name]) throw Error('No ' + (action === 'rollback' ? 'previous successful' : 'imported') + ' release for ' + name);
    }
    const initialView = this.preflight(names, releases);
    if(action==='start' && requestedRelease && names.some(name=>ownedProcess(this.state.services[name],initialView) && this.state.services[name].currentRelease!==requestedRelease))throw Error('Use restart -ReleaseId to deploy a different release to an already running service');
    const original = structuredClone(Object.fromEntries(names.map(name => [name, this.state.services[name]])));
    const changed = [];
    try {
      for (const name of names) {
        const item = this.state.services[name];
        if (action === 'start' && ownedProcess(item, initialView)) { item.desired='running';this.save();continue; }
        changed.push(name);
        await this.stopOne(item);
        item.failures = []; item.nextStartAt = 0;
        await this.launch(item, releases[name]);
        if (item.currentRelease !== releases[name]) { item.previousRelease = item.currentRelease; item.currentRelease = releases[name]; }
        this.save();
      }
      return { message: action + ' completed', services: names };
    } catch (error) {
      const restoration = [];
      for (const name of changed.reverse()) {
        const item = this.state.services[name], before = original[name];
        try {
          await this.stopOne(item);
          item.currentRelease = before.currentRelease; item.previousRelease = before.previousRelease;
          if (before.desired === 'running' && before.currentRelease) await this.launch(item, before.currentRelease);
          restoration.push(name);
        } catch { item.status = 'failed'; item.lastError = 'Previous release recovery failed; inspect logs'; item.desired = 'stopped'; }
        this.save();
      }
      this.event('operation-failed', service, { action, restored: restoration });
      throw Error(error.message + '; recovery attempted for ' + restoration.join(','));
    }
  }
  async command(options) {
    this.requestEnvFile = options['env-file'];
    if (this.state.config && this.requestEnvFile && !samePath(path.resolve(ROOT,this.requestEnvFile),this.state.config.sourceEnvFile)) throw Error('Environment is frozen for this manager; use its original environment file');
    if (options.action === 'adopt') return this.adopt(options);
    if (options.action === 'release') {
      const release = importRelease(this.dir, options['release-directory']);
      this.state.latestRelease = release.id; this.save(); this.event('release-imported', 'all', { release: release.id });
      return { message: 'Immutable release imported; running processes unchanged', release: release.id };
    }
    if (options.action === 'stop') {
      const names = targets(options.service), view = inventory(this.state);
      for (const name of names) ownedProcess(this.state.services[name], view);
      // Persist every stop intent before terminating the first process.
      for (const name of names) this.state.services[name].desired = 'stopped';
      this.save();
      for (const name of [...names].reverse()) await this.stopOne(this.state.services[name]);
      return { message: 'Requested services stopped; automatic restart disabled until start', services: names };
    }
    if (options.action === 'shutdown') {
      if (NAMES.some(name => this.state.services[name].desired !== 'stopped' || this.state.services[name].process)) throw Error('Stop all services before shutting down the supervisor');
      this.closing = true; this.state.supervisorClosing = true; this.save(); return { message: 'Supervisor stopped; use start to launch it again' };
    }
    return this.change(options.action, options.service, options['release-id']);
  }
  async monitor() {
    const view = inventory(this.state), now = Date.now();
    for (const name of START_ORDER) {
      const item = this.state.services[name];
      try {
        const actual = ownedProcess(item, view);
        if (item.process && !actual) {
          item.process = null; item.health = 'unknown';
          if (item.desired === 'running') {
            const policy = failurePolicy(item.failures, now); Object.assign(item, policy);
            item.status = policy.blocked ? 'failed' : 'backoff'; item.lastError = policy.blocked ? 'Restart limit reached; inspect logs and start manually' : 'JVM exited';
            this.event('crash', name, { nextStartAt: policy.nextStartAt, blocked: policy.blocked });
          } else item.status = 'stopped';
        }
        if (!item.process && item.desired === 'running' && item.status !== 'failed' && now >= item.nextStartAt) {
          try { item.restartCount++; await this.launch(item, item.currentRelease || this.state.latestRelease, true); }
          catch {
            if (item.process) await this.stopOne(item);
            item.desired = 'running'; const policy = failurePolicy(item.failures); Object.assign(item, policy);
            item.status = policy.blocked ? 'failed' : 'backoff'; item.lastError = 'Automatic startup failed; inspect service logs';
          }
        } else if (actual && item.desired === 'running') {
          const owners = view.ports[item.port] || [];
          if (owners.some(pid => pid !== actual.pid)) throw Error('A different process owns the service port');
          item.health = await health(item.port);
          item.status = item.health === 'UP' ? 'running' : 'degraded';
          item.unreachable = item.health === 'unreachable' ? item.unreachable + 1 : 0;
          if (now - (item.startedAt || 0) > 120000 && item.health === 'UP') item.failures = [];
          // HTTP503 often means DB/Redis/Kafka is down. Do not create restart storms.
          if (item.unreachable >= 4) {
            await this.stopOne(item); item.desired = 'running';
            const policy = failurePolicy(item.failures); Object.assign(item, policy); item.status = policy.blocked ? 'failed' : 'backoff';
            this.event('unreachable-recovery', name, { blocked: policy.blocked });
          }
        }
        if (item.errorLog) rotateFile(item.errorLog);
        if (item.nativeLog) rotateFile(item.nativeLog);
      } catch (error) { item.status = 'blocked'; item.lastError = error.message; this.event('blocked', name); }
    }
    this.save();
  }
  async run() {
    const own = windows('inventory', { pids: [process.pid], ports: [] }).processes[0];
    this.state.manager = own; this.state.supervisorClosing = false; this.save();
    const lock = path.join(this.dir, 'manager.lock');
    const descriptor = fs.openSync(lock, 'wx'); fs.writeFileSync(descriptor, JSON.stringify(own)); fs.closeSync(descriptor);
    this.event('supervisor-started', 'all', { pid: process.pid });
    for(const name of NAMES){
      const item=this.state.services[name];
      if(!item.process && item.pendingLaunch){
        const pending=item.pendingLaunch,found=windows('find-launch',{launchId:pending.id});
        if(found.length>1)throw Error('Ambiguous interrupted launch; inspect status');
        if(found[0]){
          if(!found[0].jar || !samePath(found[0].jar,pending.jar) || !samePath(found[0].executable,this.state.config.java))throw Error('Interrupted launch identity mismatch');
          item.process=found[0];item.status='starting';
        }
        item.pendingLaunch=null;this.save();
      }
    }
    const leave = () => { this.closing = true; };
    process.on('SIGINT', leave); process.on('SIGTERM', leave);
    try {
      while (!this.closing) {
        const requests = fs.readdirSync(path.join(this.dir, 'requests')).filter(name => /^\d+-[a-f0-9-]+\.json$/.test(name)).sort();
        if (requests.length) {
          const file = path.join(this.dir, 'requests', requests[0]), request = readJson(file);
          if (!/^[a-f0-9-]{36}$/.test(request?.id || '')) throw Error('Invalid request receipt ID');
          if (exists(path.join(this.dir, 'responses', request.id + '.json'))) { fs.unlinkSync(file); continue; }
          this.state.operation = { id: request.id, action: request.options.action, service: request.options.service, startedAt: new Date().toISOString() }; this.save();
          let response;
          try { response = { ok: true, ...await this.command(request.options) }; }
          catch (error) { response = { ok: false, error: error.message }; }
          this.state.operation = null; this.state.lastOperation = { id: request.id, ok: response.ok, completedAt: new Date().toISOString() }; this.save();
          atomicJson(path.join(this.dir, 'responses', request.id + '.json'), response); fs.unlinkSync(file);
        } else if (Date.now() - this.lastMonitor > 5000) {
          try { await this.monitor(); this.state.monitorError=null; }
          catch { this.state.monitorError='Process inventory temporarily unavailable; no unknown process was signaled';this.event('monitor-error','all');this.save(); }
          this.lastMonitor = Date.now();
        }
        await sleep(200);
      }
    } finally {
      this.state.manager = null; this.state.supervisorClosing = false; this.save();
      if (readJson(lock)?.pid === process.pid) fs.unlinkSync(lock);
    }
  }
}

async function ensureDaemon(dir, owner) {
  const lock = path.join(dir, 'manager.lock'), existing = readJson(lock);
  if (existing) {
    const actual = windows('inventory', { pids: [existing.pid], ports: [] }).processes[0];
    if (sameProcess(existing, actual)) {
      if (readJson(stateFile(dir))?.supervisorClosing) { await sleep(200); return ensureDaemon(dir, owner); }
      return;
    }
    if (actual) throw Error('Supervisor lock belongs to a reused/foreign PID; inspect before proceeding');
    if (readJson(lock)?.pid === existing.pid) { try { fs.unlinkSync(lock); } catch (error) { if (error.code !== 'ENOENT') throw error; } }
  }
  const bootstrap = path.join(dir, 'bootstrap.lock');
  let descriptor;
  try { descriptor = fs.openSync(bootstrap, 'wx'); fs.writeFileSync(descriptor, JSON.stringify({ pid: process.pid })); }
  catch (error) {
    if (error.code !== 'EEXIST') throw error;
    const previous = readJson(bootstrap);
    if (previous?.pid && !pidAlive(previous.pid)) { fs.unlinkSync(bootstrap); return ensureDaemon(dir, owner); }
    const until = Date.now() + 25000;
    while (Date.now() < until) { if (readJson(lock)) return; await sleep(150); }
    throw Error('Another manager startup is in progress; inspect status');
  }
  try {
    const bootstrapLog=path.join(dir,'logs/supervisor-bootstrap.log');rotateFile(bootstrapLog,1024*1024,3);
    const output = fs.openSync(bootstrapLog, 'a');
    const child = spawn(process.execPath, [SCRIPT, 'daemon', '--state', dir, '--port-base', String(owner.portBase)],
      { cwd: ROOT, windowsHide: true, detached: true, stdio: ['ignore', output, output] });
    child.unref(); fs.closeSync(output);
    const until = Date.now() + 25000;
    while (Date.now() < until) { if (readJson(lock)?.pid === child.pid) return; if (!pidAlive(child.pid)) break; await sleep(150); }
    throw Error('Supervisor failed to start; inspect supervisor-bootstrap.log');
  } finally { fs.closeSync(descriptor); if (readJson(bootstrap)?.pid === process.pid) fs.unlinkSync(bootstrap); }
}
function showStatus(dir, owner, json) {
  const state = validateState(readJson(stateFile(dir), initialState(owner)), owner);
  const lock = readJson(path.join(dir, 'manager.lock'));
  const view = inventory(state, lock?.pid ? [lock.pid] : []);
  const running = !!lock && sameProcess(lock, view.processes.find(p => p.pid === lock.pid));
  const result = { supervisor: running ? 'running' : 'stopped', supervisorPid: running ? lock.pid : null,
    stateDirectory: dir, operation: state.operation, services: NAMES.map(name => {
      const item = state.services[name]; let identity = false;
      try { identity = !!ownedProcess(item, view); } catch { /* report conflict; never signal it */ }
      return { name, port: item.port, pid: identity ? item.process.pid : null, desired: item.desired,
        status: item.process && !identity ? 'identity-lost' : item.status, health: identity ? item.health : 'unknown',
        release: item.currentRelease, previousRelease: item.previousRelease, restarts: item.restartCount,
        log: item.logFile, error: item.lastError || null };
    }) };
  if (json) console.log(JSON.stringify(result, null, 2));
  else { console.log(`Supervisor: ${result.supervisor}  State: ${dir}`); console.table(result.services.map(item => ({ service: item.name, port: item.port, pid: item.pid, desired: item.desired, status: item.status, health: item.health, restarts: item.restarts, release: item.release }))); if (state.operation) console.log('Operation in progress: ' + state.operation.action); }
}
async function main() {
  if (process.platform !== 'win32') throw Error('The dev service manager currently supports Windows/PowerShell 7 only');
  const options = argumentsFrom(process.argv.slice(2)), { dir, owner } = ownedDirectory(options.state, Number(options['port-base']));
  if (options.action === 'daemon') return new Supervisor(dir, owner).run();
  if (options.action === 'status') return showStatus(dir, owner, options.json);
  if (options.action === 'logs') {
    const state = validateState(readJson(stateFile(dir), initialState(owner)), owner);
    const file = options.service === 'all' || options.stream === 'events' ? path.join(dir, 'logs/events.log')
      : options.stream === 'stderr' ? path.join(dir, 'logs', options.service, 'stderr.log') : state.services[options.service].logFile;
    if (!file || !inside(ROOT, file)) throw Error('No log file is available yet');
    console.log(tail(file, Number(options.tail)));
    if (options.follow) {
      let offset = exists(file) ? fs.statSync(file).size : 0;
      while (true) {
        await sleep(500); if (!exists(file)) continue;
        const size = fs.statSync(file).size; if (size < offset) offset = 0;
        if (size > offset) { const fd = fs.openSync(file, 'r'); try { const buffer = Buffer.alloc(Math.min(size - offset, 1024 * 1024)); const bytes = fs.readSync(fd, buffer, 0, buffer.length, offset); offset += bytes; process.stdout.write(buffer.subarray(0, bytes)); } finally { fs.closeSync(fd); } }
      }
    }
    return;
  }
  await ensureDaemon(dir, owner);
  const id = crypto.randomUUID(), file = path.join(dir, 'requests', Date.now() + '-' + id + '.json');
  atomicJson(file, { id, options });
  const responseFile = path.join(dir, 'responses', id + '.json'), until = Date.now() + 600000;
  while (Date.now() < until) {
    const response = readJson(responseFile);
    if (response) {
      if (!response.ok) throw Error(response.error);
      if (options.action === 'shutdown') { const untilClosed=Date.now()+10000;while (exists(path.join(dir,'manager.lock')) && Date.now()<untilClosed) await sleep(100); }
      console.log(options.json ? JSON.stringify(response, null, 2) : response.message + (response.release ? ': ' + response.release : '')); return;
    }
    const lock = readJson(path.join(dir, 'manager.lock')); if (!lock || !pidAlive(lock.pid)) throw Error('Supervisor stopped while processing request; check status before retrying');
    await sleep(200);
  }
  throw Error('Operation still pending; use status/lastOperation before retrying');
}
if (process.argv[1] && samePath(process.argv[1], SCRIPT)) main().catch(error => { console.error(error.message); process.exitCode = 1; });
