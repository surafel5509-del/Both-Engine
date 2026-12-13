package com.ugse.studio.script

import com.ugse.studio.engine.ObjectRuntime
import com.ugse.studio.model.Vec3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Tree-walking evaluator for [Program]. One [ScriptInstance] is created per
 * (object, script) pair and lives for the scene lifetime, so `var` declarations at
 * top level behave like instance fields (Unity/Godot style).
 *
 * Safety limits: instruction budget per call, bounded loop iterations, bounded
 * call depth. A runaway script is reported and stopped instead of freezing the
 * device.
 */
class ScriptInstance(
    val scriptId: String,
    val program: Program,
    val sourceName: String,
    private val host: ScriptHost
) {
    companion object {
        const val MAX_INSTRUCTIONS_PER_CALL = 200_000
        const val MAX_LOOP_ITERATIONS = 100_000
        const val MAX_CALL_DEPTH = 64
    }

    private val globals = HashMap<String, Value>()

    /** Root scope: variables declared at the top level of the script. */
    private val rootScope = Scope(null)
    private val functions = HashMap<String, FunctionDecl>().apply {
        program.functions.forEach { putIfAbsent(it.name, it) }
    }

    private var budget = MAX_INSTRUCTIONS_PER_CALL
    private var callDepth = 0
    private var started = false
    var lastError: String? = null
        private set

    /** Set when the object owning this script was destroyed. */
    var disabled = false

    fun start() {
        started = true
        resetBudget()
        runTopLevel()
        invokeIfPresent("onStart", emptyList())
    }

    fun update(dt: Float) {
        if (!started) start()
        invokeIfPresent("onUpdate", listOf(Value.Num(dt.toDouble())))
    }

    fun collision(other: ObjectRuntime?, tag: String) {
        invokeIfPresent("onCollision", listOf(Value.ofNullable(other), Value.Str(tag)))
    }

    fun trigger(other: ObjectRuntime?, entered: Boolean) {
        invokeIfPresent(if (entered) "onTriggerEnter" else "onTriggerExit", listOf(Value.ofNullable(other)))
    }

    fun evalExpression(source: String): Value {
        val program = ScriptAnalyzer.compile(source)
        if (program.hasErrors) {
            throw RuntimeScriptError(
                program.diagnostics.first { it.severity == DiagnosticSeverity.Error }.message, 1, 1
            )
        }
        resetBudget()
        val stmts = program.statements
        return if (stmts.isEmpty()) Value.Null else {
            if (stmts.size == 1 && stmts[0] is Stmt.ExprStmt) eval((stmts[0] as Stmt.ExprStmt).expr)
            else {
                for (s in stmts) execute(s)
                Value.Null
            }
        }
    }

    // ------------------------------------------------------------------ core

    private fun resetBudget() {
        budget = MAX_INSTRUCTIONS_PER_CALL
        callDepth = 0
    }

    private fun tick(expr: Expr) {
        budget--
        if (budget <= 0) {
            throw RuntimeScriptError(
                "Script budget exceeded - possible infinite loop (max ${MAX_INSTRUCTIONS_PER_CALL} steps per frame)",
                expr.line, expr.column
            )
        }
    }

    private fun runTopLevel() {
        try {
            // Top-level statements run in the ROOT scope so `var speed = 0` at the
            // top of a script behaves like an instance field visible in every
            // event handler (Unity/Godot style).
            for (s in program.statements) execute(s, rootScope)
        } catch (e: ReturnSignal) {
            // returning from top level simply ends the script
        } catch (e: BreakSignal) {
            report("'break' outside a loop", 1, 1)
        } catch (e: ContinueSignal) {
            report("'continue' outside a loop", 1, 1)
        } catch (e: RuntimeScriptError) {
            report(e.message ?: "Runtime error", e.line, e.column)
        } catch (e: DestroyedException) {
            disabled = true
        } catch (e: StackOverflowError) {
            report("Stack overflow (recursion too deep)", 1, 1)
        } catch (e: Exception) {
            report(e.message ?: e.javaClass.simpleName, 1, 1)
        }
    }

    private fun invokeIfPresent(name: String, args: List<Value>) {
        if (disabled) return
        val fn = functions[name] ?: return
        try {
            callFunction(fn, args)
        } catch (e: ReturnSignal) {
            // normal
        } catch (e: RuntimeScriptError) {
            report("$name(): ${e.message}", e.line, e.column)
        } catch (e: DestroyedException) {
            disabled = true
        } catch (e: ScriptTimeoutException) {
            report("$name(): ${e.message}", fn.line, fn.column)
        } catch (e: StackOverflowError) {
            report("$name(): stack overflow", fn.line, fn.column)
        } catch (e: Exception) {
            report("$name(): ${e.message ?: e.javaClass.simpleName}", fn.line, fn.column)
        }
    }

    private fun report(message: String, line: Int, column: Int) {
        lastError = "$message at line $line, column $column"
        host.log("error", "$sourceName: $lastError")
    }

    private fun callFunction(fn: FunctionDecl, args: List<Value>): Value? {
        if (callDepth >= MAX_CALL_DEPTH) {
            throw RuntimeScriptError("Maximum call depth (${MAX_CALL_DEPTH}) exceeded in '${fn.name}'", fn.line, fn.column)
        }
        callDepth++
        val scope = Scope(rootScope)
        for ((i, param) in fn.params.withIndex()) {
            val supplied = args.getOrNull(i)
            val v = supplied ?: param.defaultValue?.let { eval(it, scope) } ?: Value.Null
            scope.declare(param.name, v)
        }
        try {
            executeBlock(fn.body, scope)
        } finally {
            callDepth--
        }
        return null
    }

    /** Executes a block in a fresh nested scope. */
    private fun executeBlock(block: Stmt.Block, parent: Scope) {
        val scope = Scope(parent)
        for (s in block.statements) execute(s, scope)
    }

    class Scope(val parent: Scope?) {
        private val vars = HashMap<String, Value>()

        fun get(name: String): Value? = vars[name] ?: parent?.get(name)

        fun declare(name: String, v: Value) { vars[name] = v }

        /** Assignment prefers the nearest enclosing declaration. */
        fun assign(name: String, v: Value): Boolean {
            if (vars.containsKey(name)) { vars[name] = v; return true }
            return parent?.assign(name, v) ?: false
        }
    }

    // ------------------------------------------------------------- statements

    private fun execute(stmt: Stmt, scope: Scope = Scope(rootScope)) {
        when (stmt) {
            is Stmt.VarDecl -> {
                val v = stmt.value?.let { eval(it, scope) } ?: Value.Null
                if (scope === rootScope) globals[stmt.name] = v
                scope.declare(stmt.name, v)
            }
            is Stmt.Assign -> assign(stmt, scope)
            is Stmt.ExprStmt -> eval(stmt.expr, scope)
            is Stmt.If -> {
                if (eval(stmt.condition, scope).truthy()) execute(stmt.thenBranch, scope)
                else stmt.elseBranch?.let { execute(it, scope) }
            }
            is Stmt.While -> {
                var iterations = 0
                while (eval(stmt.condition, scope).truthy()) {
                    if (++iterations > MAX_LOOP_ITERATIONS) {
                        throw RuntimeScriptError(
                            "Loop exceeded ${MAX_LOOP_ITERATIONS} iterations", stmt.line, stmt.column
                        )
                    }
                    try {
                        execute(stmt.body, scope)
                    } catch (e: BreakSignal) { break } catch (e: ContinueSignal) { continue }
                }
            }
            is Stmt.ForEach -> {
                val iterable = eval(stmt.iterable, scope)
                val seq: List<Value> = (iterable as? Value.ListV)?.items?.toList() ?: emptyList()
                for (v in seq) {
                    scope.declare(stmt.name, v)
                    try {
                        execute(stmt.body, scope)
                    } catch (e: BreakSignal) { break } catch (e: ContinueSignal) { continue }
                }
            }
            is Stmt.Return -> throw ReturnSignal(stmt.value?.let { eval(it, scope) })
            is Stmt.Break -> throw BreakSignal()
            is Stmt.Continue -> throw ContinueSignal()
            is Stmt.Block -> executeBlock(stmt, scope)
        }
    }

    private fun assign(stmt: Stmt.Assign, scope: Scope) {
        val newValue = eval(stmt.value, scope)
        val value = when (stmt.op) {
            Tok.Assign -> newValue
            Tok.PlusAssign -> binary(Tok.Plus, eval(stmt.target, scope), newValue)
            Tok.MinusAssign -> binary(Tok.Minus, eval(stmt.target, scope), newValue)
            Tok.StarAssign -> binary(Tok.Star, eval(stmt.target, scope), newValue)
            Tok.SlashAssign -> binary(Tok.Slash, eval(stmt.target, scope), newValue)
            else -> newValue
        }
        when (val target = stmt.target) {
            is Expr.Ident -> {
                if (scope.assign(target.name, value)) return
                // Assignment to an undeclared name declares it in the root scope
                // (so `x = 1` in a function behaves like a new field), but a
                // later read in a *deeper* scope must not silently create it.
                setGlobal(target.name, value)
                rootScope.declare(target.name, value)
            }
            is Expr.Member -> {
                if (stmt.lastPosition) {
                    // Statement form: delegate to the object's set(), so every
                    // property (including runtime state) is assignable.
                    val receiver = eval(target.target, scope)
                    if (receiver !is Value.Obj) {
                        throw RuntimeScriptError(
                            "Cannot assign to a property of a non-object", stmt.line, stmt.column
                        )
                    }
                    Builtins.objectMethod(
                        receiver.runtime, "set", listOf(Value.Str(target.name), value),
                        host, stmt.line, stmt.column, this
                    )
                } else {
                    MemberAdapter.set(target, value, this, scope)
                }
            }
            is Expr.Index -> {
                val container = eval(target.target, scope)
                if (container is Value.ListV) {
                    val i = eval(target.index, scope).asInt()
                    if (i in container.items.indices) container.items[i] = value
                    else throw RuntimeScriptError("List index $i out of bounds", target.line, target.column)
                } else {
                    throw RuntimeScriptError("Cannot assign to an index of a non-list", target.line, target.column)
                }
            }
            else -> throw RuntimeScriptError("Invalid assignment target", stmt.line, stmt.column)
        }
    }

    // ------------------------------------------------------------ expressions

    internal fun eval(expr: Expr, scope: Scope = Scope(rootScope)): Value {
        tick(expr)
        return when (expr) {
            is Expr.NumLit -> Value.Num(expr.value)
            is Expr.StrLit -> Value.Str(expr.value)
            is Expr.BoolLit -> Value.Bool(expr.value)
            is Expr.NullLit -> Value.Null
            is Expr.Ident -> resolveIdent(expr, scope)
            is Expr.Member -> MemberAdapter.get(expr, this, scope)
            is Expr.Index -> {
                val container = eval(expr.target, scope)
                val idx = eval(expr.index, scope).asInt()
                if (container is Value.ListV) container.items.getOrNull(idx) ?: Value.Null
                else Value.Null
            }
            is Expr.Call -> call(expr, scope)
            is Expr.Unary -> {
                val v = eval(expr.operand, scope)
                when (expr.op) {
                    Tok.Minus -> Value.Num(-v.asDouble())
                    Tok.Not, Tok.Not2 -> Value.Bool(!v.truthy())
                    else -> v
                }
            }
            is Expr.Binary -> {
                if (expr.op == Tok.And || expr.op == Tok.And2) {
                    val l = eval(expr.left, scope)
                    if (!l.truthy()) Value.Bool(false) else Value.Bool(eval(expr.right, scope).truthy())
                } else if (expr.op == Tok.Or || expr.op == Tok.Or2) {
                    val l = eval(expr.left, scope)
                    if (l.truthy()) Value.Bool(true) else Value.Bool(eval(expr.right, scope).truthy())
                } else {
                    binary(expr.op, eval(expr.left, scope), eval(expr.right, scope))
                }
            }
            is Expr.Ternary -> if (eval(expr.condition, scope).truthy()) eval(expr.a, scope) else eval(expr.b, scope)
            is Expr.ListLit -> Value.ListV(expr.items.map { eval(it, scope) }.toMutableList())
            is Expr.RangeExpr -> {
                val from = eval(expr.from, scope).asInt()
                val to = eval(expr.to, scope).asInt()
                val step = expr.step?.let { eval(it, scope).asInt() } ?: if (to < from) -1 else 1
                val list = ArrayList<Value>()
                var i = from
                var guard = 0
                if (step == 0) throw RuntimeScriptError("Range step cannot be 0", expr.line, expr.column)
                while ((step > 0 && i <= to) || (step < 0 && i >= to)) {
                    list.add(Value.Num(i.toDouble()))
                    i += step
                    if (++guard > MAX_LOOP_ITERATIONS) break
                }
                Value.ListV(list)
            }
        }
    }

    private fun resolveIdent(expr: Expr.Ident, scope: Scope): Value {
        scope.get(expr.name)?.let { return it }
        if (expr.name == "self" || expr.name == "this") return Value.ofNullable(host.selfObject())
        when (expr.name) {
            "PI" -> return Value.Num(Math.PI)
            "true" -> return Value.Bool(true)
            "false" -> return Value.Bool(false)
            "null" -> return Value.Null
        }
        // Reading an undeclared identifier yields null, like a dynamic language,
        // but it is logged so typos are findable in the console.
        host.log("warn", "$sourceName: unknown identifier '${expr.name}' (line ${expr.line})")
        return Value.Null
    }

    private fun call(expr: Expr.Call, scope: Scope): Value {
        // User function?
        if (expr.callee is Expr.Ident) {
            val name = expr.callee.name
            functions[name]?.let { fn ->
                val args = expr.args.map { eval(it, scope) }
                callDepth++
                try {
                    val fnScope = Scope(rootScope)
                    for ((i, p) in fn.params.withIndex()) {
                        val supplied = args.getOrNull(i)
                        fnScope.declare(p.name, supplied ?: p.defaultValue?.let { eval(it, fnScope) } ?: Value.Null)
                    }
                    executeBlock(fn.body, fnScope)
                    return Value.Null
                } catch (e: ReturnSignal) {
                    return e.value ?: Value.Null
                } finally {
                    callDepth--
                }
            }
            // Builtin?
            if (Builtins.isBuiltin(name)) {
                val args = expr.args.map { eval(it, scope) }
                return Builtins.invoke(name, args, host, expr.line, expr.column, this)
            }
        }
        if (expr.callee is Expr.Member) {
            val target = eval(expr.callee.target, scope)
            val args = expr.args.map { eval(it, scope) }
            return MemberAdapter.callMethod(
                target, expr.callee.name, args, this, host, expr.line, expr.column, host.selfObject(), this
            )
        }
        throw RuntimeScriptError("Value is not callable", expr.line, expr.column)
    }

    private fun binary(op: Tok, l: Value, r: Value): Value {
        return when (op) {
            Tok.Plus -> when {
                l is Value.Str || r is Value.Str -> Value.Str(l.asString() + r.asString())
                else -> Value.Num(l.asDouble() + r.asDouble())
            }
            Tok.Minus -> Value.Num(l.asDouble() - r.asDouble())
            Tok.Star -> Value.Num(l.asDouble() * r.asDouble())
            Tok.Slash -> {
                val d = r.asDouble()
                // Division by zero yields NaN (never an exception): gameplay code
                // stays alive and the NaN is visible in the console.
                Value.Num(if (abs(d) < 1e-12) Double.NaN else l.asDouble() / d)
            }
            Tok.Percent -> {
                val d = r.asDouble()
                Value.Num(if (abs(d) < 1e-12) 0.0 else l.asDouble() % d)
            }
            Tok.Eq -> Value.Bool(equalsValue(l, r))
            Tok.Neq -> Value.Bool(!equalsValue(l, r))
            Tok.Lt -> Value.Bool(l.asDouble() < r.asDouble())
            Tok.Lte -> Value.Bool(l.asDouble() <= r.asDouble())
            Tok.Gt -> Value.Bool(l.asDouble() > r.asDouble())
            Tok.Gte -> Value.Bool(l.asDouble() >= r.asDouble())
            else -> throw RuntimeScriptError("Unsupported operator ${op.text}", 1, 1)
        }
    }

    private fun equalsValue(l: Value, r: Value): Boolean = when {
        l is Value.Str || r is Value.Str -> l.asString() == r.asString()
        l is Value.Obj && r is Value.Obj -> l.runtime.id == r.runtime.id
        l is Value.Bool || r is Value.Bool -> l.truthy() == r.truthy()
        l === Value.Null && r === Value.Null -> true
        l === Value.Null || r === Value.Null -> false
        else -> abs(l.asDouble() - r.asDouble()) < 1e-9
    }

    internal fun globalsSnapshot(): Map<String, Value> = globals.toMap()

    internal fun setGlobal(name: String, v: Value) { globals[name] = v }

    internal fun invokeEventHandler(name: String, args: List<Value>) = invokeIfPresent(name, args)

    internal fun callUserFunction(name: String, args: List<Value>): Value? {
        val fn = functions[name] ?: throw RuntimeScriptError("Unknown function '$name'", 1, 1)
        return try {
            callFunction(fn, args)
            Value.Null
        } catch (e: ReturnSignal) {
            e.value ?: Value.Null
        }
    }

    internal fun listOfValues(values: List<Value>) = Value.ListV(values.toMutableList())
}

/** Property access on runtime objects (`self.position`, `obj.x`, ...). */
object MemberAdapter {

    fun get(expr: Expr.Member, interp: ScriptInstance, scope: Any? = null): Value {
        // Evaluate the receiver in the caller's scope: without this, a block-local
        // variable used as `s.length` would resolve against the root scope only.
        val target = if (scope is ScriptInstance.Scope) interp.eval(expr.target, scope)
        else interp.eval(expr.target)
        return getOn(target, expr.name, expr.line, expr.column)
    }

    fun getOn(target: Value, name: String, line: Int = 1, column: Int = 1): Value = when (target) {
        is Value.Obj -> {
            val rt = target.runtime
            val obj = rt.definition
            when (name) {
                "x" -> Value.Num(rt.position.x.toDouble())
                "y" -> Value.Num(rt.position.y.toDouble())
                "z" -> Value.Num(rt.position.z.toDouble())
                "position" -> Value.ListV(mutableListOf(
                    Value.Num(rt.position.x.toDouble()),
                    Value.Num(rt.position.y.toDouble()),
                    Value.Num(rt.position.z.toDouble())
                ))
                "rotation" -> Value.ListV(mutableListOf(
                    Value.Num(rt.rotation.x.toDouble()),
                    Value.Num(rt.rotation.y.toDouble()),
                    Value.Num(rt.rotation.z.toDouble())
                ))
                "scale" -> Value.ListV(mutableListOf(
                    Value.Num(rt.scale.x.toDouble()),
                    Value.Num(rt.scale.y.toDouble()),
                    Value.Num(rt.scale.z.toDouble())
                ))
                "velocity" -> Value.ListV(mutableListOf(
                    Value.Num(rt.velocity.x.toDouble()),
                    Value.Num(rt.velocity.y.toDouble()),
                    Value.Num(rt.velocity.z.toDouble())
                ))
                "name" -> Value.Str(rt.name)
                "tag" -> Value.Str(rt.tag)
                "active" -> Value.Bool(rt.active)
                "visible" -> Value.Bool(rt.visible)
                "grounded" -> Value.Bool(rt.grounded)
                "id" -> Value.Str(rt.id)
                "state" -> Value.Str(rt.state[name]?.toString() ?: "")
                else -> {
                    // Fall back to gameplay state stored by set()/get().
                    rt.state[name]?.let { Value.Num(it.toDouble()) }
                        ?: rt.stateStrings[name]?.let { Value.Str(it) }
                        ?: Value.Null
                }
            }
        }
        is Value.ListV -> when (name) {
            "length", "size", "count" -> Value.Num(target.items.size.toDouble())
            else -> Value.Null
        }
        is Value.Str -> when (name) {
            "length", "size" -> Value.Num(target.value.length.toDouble())
            else -> Value.Null
        }
        else -> Value.Null
    }

    fun set(expr: Expr.Member, value: Value, interp: ScriptInstance, scope: Any?) {
        val target = interp.eval(expr.target)
        val name = expr.name
        if (target !is Value.Obj) {
            throw RuntimeScriptError("Cannot set '$name' on a non-object", expr.line, expr.column)
        }
        val rt = target.runtime
        val p = rt.position
        when (name) {
            "x" -> rt.position = Vec3(value.asFloat(), p.y, p.z)
            "y" -> rt.position = Vec3(p.x, value.asFloat(), p.z)
            "z" -> rt.position = Vec3(p.x, p.y, value.asFloat())
            "active" -> rt.active = value.truthy()
            "visible" -> rt.visible = value.truthy()
            else -> {
                if (value is Value.Num) rt.state[name] = value.value.toFloat()
                else rt.stateStrings[name] = value.asString()
            }
        }
    }

    fun callMethod(
        target: Value,
        method: String,
        args: List<Value>,
        interp: ScriptInstance,
        host: ScriptHost,
        line: Int,
        column: Int,
        self: ObjectRuntime? = null,
        instance: ScriptInstance? = null
    ): Value = when (target) {
        is Value.Obj -> Builtins.objectMethod(target.runtime, method, args, host, line, column, instance)
        is Value.ListV -> when (method) {
            "add", "push" -> { target.items.add(args.firstOrNull() ?: Value.Null); Value.Null }
            "get" -> target.items.getOrNull(args.firstOrNull()?.asInt() ?: 0) ?: Value.Null
            "removeAt" -> {
                val i = args.firstOrNull()?.asInt() ?: -1
                if (i in target.items.indices) target.items.removeAt(i)
                Value.Null
            }
            "clear" -> { target.items.clear(); Value.Null }
            else -> throw RuntimeScriptError("List has no method '$method'", line, column)
        }
        is Value.Str -> when (method) {
            "contains" -> Value.Bool(target.value.contains(args.firstOrNull()?.asString() ?: ""))
            "uppercase", "toUpperCase", "upper" -> Value.Str(target.value.uppercase())
            "lowercase", "toLowerCase", "lower" -> Value.Str(target.value.lowercase())
            "replace" -> Value.Str(
                target.value.replace(
                    args.getOrNull(0)?.asString() ?: "", args.getOrNull(1)?.asString() ?: ""
                )
            )
            else -> throw RuntimeScriptError("String has no method '$method'", line, column)
        }
        else -> throw RuntimeScriptError("Value has no method '$method'", line, column)
    }
}
