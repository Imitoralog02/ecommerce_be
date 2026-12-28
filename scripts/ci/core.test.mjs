import test from 'node:test';
import assert from 'node:assert/strict';
import {ROOT,ciEnvironment,requireOwnedContainer,loopbackPort,junitSummary} from './core.mjs';

test('CI replaces inherited dev credentials and never accepts endpoints from the caller',()=>{
  const env=ciEnvironment({PATH:'tools',AUTH_DB_URL:'live',AUTH_TEST_DB_URL:'live',SPRING_PROFILES_ACTIVE:'production',JWT_SECRET:'live',POSTGRES_PASSWORD:'live',REDIS_PORT:'6379'},'run',49152,49153,'fixture');
  assert.equal(env.PATH,'tools');assert.equal(env.AUTH_DB_URL,env.AUTH_TEST_DB_URL);assert.equal(env.SPRING_PROFILES_ACTIVE,undefined);assert.equal(env.JWT_SECRET,undefined);
  assert.match(env.AUTH_TEST_DB_URL,/:49152\/neora_ci_control$/);assert.equal(env.GUARD_REDIS_TEST_PORT,'49153');
  assert.equal(env.REDIS_PORT,'49153');assert.equal(env.SPRING_DATASOURCE_URL,env.AUTH_TEST_DB_URL);
  assert.equal(env.MAIL_PORT,'1');assert.equal(env.KAFKA_BOOTSTRAP_SERVERS,'127.0.0.1:1');assert.equal(env.AUTH_URL,'http://127.0.0.1:1');
});
test('container cleanup rejects foreign labels, changed names and reused identities',()=>{
  const expected={id:'id',name:'ci'},actual={Id:'id',Name:'/ci',Config:{Labels:{'neora.ci.run':'run','neora.ci.repository':ROOT}}};
  assert.doesNotThrow(()=>requireOwnedContainer(actual,expected,'run'));
  for(const value of [{...actual,Id:'other'},{...actual,Name:'/dev'},{...actual,Config:{Labels:{}}}])assert.throws(()=>requireOwnedContainer(value,expected,'run'));
});
test('only loopback ephemeral mappings are accepted',()=>{
  assert.equal(loopbackPort('127.0.0.1:49152\n'),49152);
  for(const value of ['0.0.0.0:5432','[::]:5432','127.0.0.1:80'])assert.throws(()=>loopbackPort(value));
});
test('zero, skipped, errored and failed suites cannot pass CI',()=>{
  assert.equal(junitSummary('<testsuite tests="2" failures="0" errors="0" skipped="0"></testsuite>').tests,2);
  for(const attributes of ['tests="0" failures="0" errors="0" skipped="0"','tests="2" failures="0" errors="0" skipped="1"','tests="2" failures="1" errors="0" skipped="0"','tests="2" failures="0" errors="1" skipped="0"'])assert.throws(()=>junitSummary('<testsuite '+attributes+'/>'));
  assert.throws(()=>junitSummary('<testsuite tests="1" failures="0" errors="0" skipped="0"><skipped/></testsuite>'));
});
