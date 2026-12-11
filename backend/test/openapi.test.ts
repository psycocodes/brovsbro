import { readFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import SwaggerParser from '@apidevtools/swagger-parser';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { parse } from 'yaml';
import { createTestApp, type TestApp } from './helpers.js';

const specPath = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../api/openapi.yaml');
const spec = parse(readFileSync(specPath, 'utf8')) as {
  paths: Record<string, Record<string, { 'x-status'?: string }>>;
};

const METHODS = ['get', 'post', 'patch', 'put', 'delete'];

describe('api/openapi.yaml', () => {
  it('is a valid OpenAPI 3.1 document with resolvable refs', async () => {
    await expect(SwaggerParser.validate(specPath)).resolves.toBeDefined();
  });

  it('marks every operation as implemented or spec-only', () => {
    for (const [p, item] of Object.entries(spec.paths)) {
      for (const m of METHODS.filter((m) => item[m])) {
        expect(['implemented', 'spec-only'], `${m} ${p}`).toContain(item[m]!['x-status']);
      }
    }
  });

  describe('matches the routes the server registers', () => {
    let t: TestApp;
    beforeAll(async () => {
      t = await createTestApp();
    });
    afterAll(() => t.close());

    it('implemented operations are registered; spec-only ones are not (yet)', async () => {
      const implemented: [string, string][] = [];
      for (const [p, item] of Object.entries(spec.paths)) {
        for (const m of METHODS.filter((m) => item[m])) {
          if (item[m]!['x-status'] === 'implemented') implemented.push([m.toUpperCase(), p]);
        }
      }
      // A documented, implemented route must not 404 as "route not found".
      for (const [method, p] of implemented) {
        const url = p.replace(/\{[^}]+\}/g, '00000000-0000-0000-0000-000000000000');
        const res = await t.app.inject({ method: method as 'GET', url });
        const body = res.headers['content-type']?.toString().includes('json') ? JSON.parse(res.body) : {};
        const routeMissing = res.statusCode === 404 && String(body?.error?.message).startsWith('Route ');
        expect(routeMissing, `${method} ${p} is documented as implemented but not registered`).toBe(false);
      }
      // Spec-only routes must NOT be registered yet (flip x-status when you implement them).
      for (const [p, item] of Object.entries(spec.paths)) {
        for (const m of METHODS.filter((m) => item[m])) {
          if (item[m]!['x-status'] !== 'spec-only') continue;
          const url = p.replace(/\{[^}]+\}/g, '00000000-0000-0000-0000-000000000000');
          const res = await t.app.inject({ method: m.toUpperCase() as 'GET', url });
          const body = res.headers['content-type']?.toString().includes('json') ? JSON.parse(res.body) : {};
          const routeMissing = res.statusCode === 404 && String(body?.error?.message).startsWith('Route ');
          expect(routeMissing, `${m} ${p} is marked spec-only but is registered`).toBe(true);
        }
      }
    });
  });
});
