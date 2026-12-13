// 存股獸 etftogo-member: see member.ts for the two kinds ("open", "renewal"), their fields and errors.
import { envFromDeno, handle } from "./member.ts";

Deno.serve((request) => handle(request, envFromDeno()));
