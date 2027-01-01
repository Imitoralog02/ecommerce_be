import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

export const ROOT=path.resolve(fileURLToPath(new URL('../../',import.meta.url)));
export const SERVICES=JSON.parse(fs.readFileSync(path.join(ROOT,'config/services.json'),'utf8')).map(service=>service.name);
export const MODULES=['http-guard',...SERVICES.map(name=>name+'-service')];
export const OUTPUT=path.join(ROOT,'.ci-build');
export function ciEnvironment(inherited,run,port,redisPort,password){
  const env=Object.fromEntries(Object.entries(inherited).filter(([key])=>
    !/^(?:AUTH_|BUSINESS_|CATALOG_|CUSTOMER_|ORDER_|NOTIFICATION_|INVENTORY_|PAYMENT_|SEPAY_|GATEWAY_|SPRING_|JWT_|PASSWORD_|INTERNAL_|POSTGRES_|REDIS_|GUARD_|KAFKA_|MAIL_|APP_|VITE_|NEORA_CI)/i.test(key) &&
    !['JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','JAVA_OPTS','GRADLE_OPTS'].includes(key.toUpperCase())));
  const url=`jdbc:postgresql://127.0.0.1:${port}/neora_ci_control`;
  const result={...env,CI:'true',NEORA_CI:'true',NEORA_CI_RUN:run,
    AUTH_TEST_DB_URL:`jdbc:postgresql://127.0.0.1:${port}/neora_ci_control`,
    BUSINESS_TEST_DB_URL:`jdbc:postgresql://127.0.0.1:${port}/neora_ci_control`,
    AUTH_TEST_DB_USERNAME:'neora_ci_test',BUSINESS_TEST_DB_USERNAME:'neora_ci_test',
    AUTH_TEST_DB_PASSWORD:password,BUSINESS_TEST_DB_PASSWORD:password,
    GUARD_REDIS_TEST_PORT:String(redisPort),
    REDIS_HOST:'127.0.0.1',REDIS_PORT:String(redisPort),
    SPRING_DATA_REDIS_HOST:'127.0.0.1',SPRING_DATA_REDIS_PORT:String(redisPort),
    SPRING_DATASOURCE_URL:url,SPRING_DATASOURCE_USERNAME:'neora_ci_test',SPRING_DATASOURCE_PASSWORD:password,
    MAIL_HOST:'127.0.0.1',MAIL_PORT:'1',SPRING_MAIL_HOST:'127.0.0.1',SPRING_MAIL_PORT:'1',
    KAFKA_BOOTSTRAP_SERVERS:'127.0.0.1:1',SPRING_KAFKA_BOOTSTRAP_SERVERS:'127.0.0.1:1',SPRING_KAFKA_LISTENER_AUTO_STARTUP:'false'};
  for(const service of ['AUTH','CATALOG','ORDER','CUSTOMER','NOTIFICATION','INVENTORY','PAYMENT']){
    result[service+'_DB_URL']=url;result[service+'_DB_USERNAME']='neora_ci_test';result[service+'_DB_PASSWORD']=password;
  }
  for(const service of ['AUTH','CATALOG','CART','ORDER','CUSTOMER','NOTIFICATION','INVENTORY','PAYMENT'])result[service+'_URL']='http://127.0.0.1:1';
  return result;
}
export function requireOwnedContainer(actual,expected,run){
  if(!actual || actual.Id!==expected.id || actual.Name!=='/'+expected.name ||
     actual.Config?.Labels?.['neora.ci.run']!==run || actual.Config?.Labels?.['neora.ci.repository']!==ROOT){
    throw Error('CI container identity changed; refusing cleanup');
  }
}
export function loopbackPort(mapping){
  const match=mapping.trim().match(/^127\.0\.0\.1:(\d+)$/);
  if(!match || Number(match[1])<1024)throw Error('CI Docker port must be loopback and ephemeral');
  return Number(match[1]);
}
export function junitSummary(xml){
  const header=xml.match(/<testsuite\b[^>]*>/)?.[0];
  if(!header)throw Error('Missing JUnit suite');
  const number=name=>{const value=header.match(new RegExp(`\\b${name}=["'](\\d+)["']`));if(!value)throw Error('Missing JUnit '+name);return Number(value[1]);};
  const result={tests:number('tests'),failures:number('failures'),errors:number('errors'),skipped:number('skipped')};
  if(!result.tests || result.failures || result.errors || result.skipped || /<skipped\b/.test(xml))throw Error('Zero/skipped/failed CI tests');
  return result;
}
export function filesBelow(folder){
  if(!fs.existsSync(folder))return [];
  return fs.readdirSync(folder,{withFileTypes:true}).flatMap(item=>{
    const target=path.join(folder,item.name);
    if(item.isSymbolicLink())throw Error('Unexpected linked source/report path');
    return item.isDirectory()?filesBelow(target):[target];
  });
}
export function validateReports(){
  let tests=0,suites=0;
  for(const module of MODULES){
    const reports=filesBelow(path.join(OUTPUT,module,'test-results/test')).filter(file=>/^TEST-.+\.xml$/.test(path.basename(file)));
    if(!reports.length)throw Error('Missing test reports: '+module);
    for(const report of reports){tests+=junitSummary(fs.readFileSync(report,'utf8')).tests;suites++;}
    // A missing/excluded PostgreSQL/Redis class must not produce a green build.
    const conditional=filesBelow(path.join(ROOT,module,'src/test/java')).filter(file=>file.endsWith('.java') && fs.readFileSync(file,'utf8').includes('@EnabledIfEnvironmentVariable'));
    for(const file of conditional){
      const source=fs.readFileSync(file,'utf8'),pkg=source.match(/^package\s+([^;]+);/m)?.[1];
      const expected='TEST-'+pkg+'.'+path.basename(file,'.java')+'.xml';
      if(!reports.some(report=>path.basename(report)===expected))throw Error('Missing required integration suite: '+expected);
    }
  }
  for(const name of SERVICES){
    const jar=path.join(OUTPUT,name+'-service/libs/'+name+'-service-0.1.0-SNAPSHOT.jar');
    if(!fs.existsSync(jar)||!fs.statSync(jar).size)throw Error('Missing service bootJar: '+name);
  }
  return {tests,suites,skipped:0,failures:0,serviceJars:SERVICES.length};
}
