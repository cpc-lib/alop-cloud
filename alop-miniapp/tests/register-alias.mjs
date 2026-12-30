import { registerHooks } from 'node:module';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const srcRoot = path.resolve(__dirname, '..', 'src');

registerHooks({
  resolve(specifier, context, nextResolve) {
    if (specifier === '@/config/env') {
      return {
        url: 'data:text/javascript,' + encodeURIComponent("export const API_BASE_URL = 'http://127.0.0.1:48080';"),
        shortCircuit: true,
      };
    }
    if (specifier.startsWith('@/')) {
      const rel = specifier.slice(2);
      const target = path.join(srcRoot, rel.endsWith('.ts') || rel.endsWith('.js') ? rel : `${rel}.ts`);
      return { url: pathToFileURL(target).href, shortCircuit: true };
    }
    return nextResolve(specifier, context);
  },
});
