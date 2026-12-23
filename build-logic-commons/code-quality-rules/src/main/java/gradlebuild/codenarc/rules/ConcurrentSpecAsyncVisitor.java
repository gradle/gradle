/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package gradlebuild.codenarc.rules;

import org.codehaus.groovy.ast.expr.ClosureExpression;
import org.codehaus.groovy.ast.expr.Expression;
import org.codehaus.groovy.ast.expr.MethodCallExpression;
import org.codehaus.groovy.ast.expr.TupleExpression;
import org.codenarc.rule.AbstractAstVisitor;
import org.codenarc.util.AstUtil;

import java.util.List;

public class ConcurrentSpecAsyncVisitor extends AbstractAstVisitor {

    @Override
    public void visitMethodCallExpression(MethodCallExpression call) {
        if (isFirstVisit(call) && call.isImplicitThis() && AstUtil.isMethodNamed(call, "async") && hasSingleClosureArgument(call)) {
            addViolation(call, "Qualify async { ... } calls with this.async { ... } so Groovy 6+ parses them as method calls rather than async closure expressions");
        }
        super.visitMethodCallExpression(call);
    }

    private static boolean hasSingleClosureArgument(MethodCallExpression call) {
        Expression arguments = call.getArguments();
        if (arguments instanceof TupleExpression) {
            List<Expression> expressions = ((TupleExpression) arguments).getExpressions();
            return expressions.size() == 1 && expressions.get(0) instanceof ClosureExpression;
        }
        return false;
    }
}
