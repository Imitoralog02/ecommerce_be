import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { parseEnv, failurePolicy, compatible, rotateFile, tail, sameProcess, inside,serviceEnvironmentFile,fileHash } from './core.mjs';

test('dotenv is literal and never evaluated as shell code', () => {
  assert.deepEqual(parseEnv('# comment\nA=$(Get-Secret)\nB=`whoami`\nC=value=with=equals'), { A:'$(Get-Secret)', B:'`whoami`', C:'value=with=equals' });
  assert.throws(() => parseEnv('not an assignment'), /line 1/);
  assert.throws(() => parseEnv('SPRING_PROFILES_INCLUDE=dev, production'), /dev-only/);
});
test('per-service frozen configuration rejects changed files and paths outside its owner',()=>{
  const folder=fs.mkdtempSync(path.join(os.tmpdir(),'neora-env-test-')),file=path.join(folder,'customer.private.json');
  try{
    fs.writeFileSync(file,'{"FIXTURE":"literal"}');
    const config={serviceEnvironments:{customer:{file:'customer.private.json',sha256:fileHash(file)}}};
    assert.equal(serviceEnvironmentFile(folder,config,'customer'),file);
    assert.equal(serviceEnvironmentFile(folder,config,'payment'),path.join(folder,'environment.private.json'));
    fs.appendFileSync(file,' ');assert.throws(()=>serviceEnvironmentFile(folder,config,'customer'),/changed/);
    config.serviceEnvironments.customer.file='../outside.json';assert.throws(()=>serviceEnvironmentFile(folder,config,'customer'));
  }finally{fs.unlinkSync(file);fs.rmdirSync(folder);}
});
test('bounded backoff opens circuit after five failures and ages old failures out', () => {
  let failures=[];
  for (let i=0;i<5;i++) { const result=failurePolicy(failures,100000+i); assert.equal(result.blocked,i===4);assert.ok(result.nextStartAt<=130005);failures=result.failures; }
  assert.equal(failurePolicy(failures,500000).blocked,false);
});
test('code rollback rejects changed database migrations', () => {
  assert.doesNotThrow(() => compatible({files:{auth:{migrationsHash:'same'}}},{files:{auth:{migrationsHash:'same'}}},['auth']));
  assert.throws(() => compatible({files:{auth:{migrationsHash:'old'}}},{files:{auth:{migrationsHash:'new'}}},['auth']), /migration signature/);
});
test('process identity requires creation, executable and complete command hash', () => {
  const p={pid:123,created:'2026-01-01',executable:'C:/java.exe',commandHash:'abcd'};
  assert.equal(sameProcess(p,{...p}),true);
  for (const change of [{created:'later'},{commandHash:'other'},{executable:'C:/other.exe'},{pid:124}]) assert.equal(sameProcess(p,{...p,...change}),false);
});
test('file containment rejects sibling prefix and traversal', () => {
  assert.equal(inside('C:/work/state','C:/work/state2/file'),false);
  assert.equal(inside('C:/work/state','C:/work/state/../outside'),false);
  assert.equal(inside('C:/work/state','C:/work/state/logs/file'),true);
});
test('native log rotation preserves append target and retains bounded history', () => {
  const folder=fs.mkdtempSync(path.join(os.tmpdir(),'neora-log-test-')),file=path.join(folder,'stderr.log');
  try {
    const fd=fs.openSync(file,'a');fs.writeSync(fd,'line1\nline2\n');rotateFile(file,5,2);
    fs.writeSync(fd,'after\n');fs.closeSync(fd);
    assert.equal(fs.readFileSync(file,'utf8'),'after\n');assert.match(fs.readFileSync(file+'.1','utf8'),/line1/);
    rotateFile(file,5,2);fs.appendFileSync(file,'third\n');rotateFile(file,5,2);
    assert.equal(fs.existsSync(file+'.3'),false);
    assert.match(tail(file+'.1',1),/third/);
  } finally { for(const name of fs.readdirSync(folder))fs.unlinkSync(path.join(folder,name));fs.rmdirSync(folder); }
});
