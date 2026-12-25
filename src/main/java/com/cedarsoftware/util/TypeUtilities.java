package com.cedarsoftware.util;

import java.lang.reflect.Array;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.GenericDeclaration;
import java.lang.reflect.Member;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Useful APIs for working with Java types, including resolving type variables and generic types.
 *
 * @author John DeRegnaucourt (jdereg@gmail.com)
 *         <br>
 *         Copyright (c) Cedar Software LLC
 *         <br><br>
 *         Licensed under the Apache License, Version 2.0 (the "License");
 *         you may not use this file except in compliance with the License.
 *         You may obtain a copy of the License at
 *         <br><br>
 *         <a href="http://www.apache.org/licenses/LICENSE-2.0">License</a>
 *         <br><br>
 *         Unless required by applicable law or agreed to in writing, software
 *         distributed under the License is distributed on an "AS IS" BASIS,
 *         WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *         See the License for the specific language governing permissions and
 *         limitations under the License.
 */
public class TypeUtilities {
    /**
     * resolveType() answers, kept on a class (a ClassValue): rootContext -> (typeToResolve -> resolved). A resolution
     * is kept on its owner: of the classes the two types refer to, the one whose ClassLoader has all the others' as
     * ancestors (see {@link #owner(Type, Type)}). Everything the entry refers to is then loaded by the owner's loader
     * or an ancestor of it, so the entry never keeps a class alive longer than the owner, and it goes away with the
     * owner. A lookup takes no lock and writes nothing. (It was a bounded, locking LRU cache that held its classes
     * until evicted: a generic field kept its class, and the class's loader, in memory.)
     */
    private static final ClassValue<Map<Type, Map<Type, Type>>> RESOLVED =
            new ClassValue<Map<Type, Map<Type, Type>>>() {
                @Override
                protected Map<Type, Map<Type, Type>> computeValue(Class<?> owner) {
                    return new ConcurrentHashMap<>();
                }
            };

    /** Stands for "the types involve classes of unrelated ClassLoaders": such a resolution is not cached. */
    private static final class UnrelatedLoaders {
    }
    private static final Class<?> UNRELATED = UnrelatedLoaders.class;

    // Per component class, its array class: avoids Array.newInstance() allocations
    private static final ClassValue<Class<?>> ARRAY_CLASS_CACHE = new ClassValue<Class<?>>() {
        @Override
        protected Class<?> computeValue(Class<?> componentClass) {
            return Array.newInstance(componentClass, 0).getClass();
        }
    };

    /**
     * Made constructor private - this class is static.
     */
    private TypeUtilities() {}

    /**
     * Extracts the raw Class from a given Type.
     * For example, for List<String> it returns List.class.
     *
     * @param type the type to inspect. If type is null, the return is null.
     * @return the raw class behind the type
     */
    public static Class<?> getRawClass(Type type) {
        if (type == null) {
            return null;
        }
        if (type instanceof Class<?>) {
            // Simple non-generic type.
            return (Class<?>) type;
        } else if (type instanceof ParameterizedType) {
            // For something like List<String>, return List.class.
            ParameterizedType pType = (ParameterizedType) type;
            Type rawType = pType.getRawType();
            if (rawType instanceof Class<?>) {
                return (Class<?>) rawType;
            } else {
                throw new IllegalArgumentException("Unexpected raw type: " + rawType);
            }
        } else if (type instanceof GenericArrayType) {
            // For a generic array type (e.g., T[] or List<String>[]),
            // first get the component type, then build an array class.
            GenericArrayType arrayType = (GenericArrayType) type;
            Type componentType = arrayType.getGenericComponentType();
            Class<?> componentClass = getRawClass(componentType);
            return getArrayClass(componentClass);
        } else if (type instanceof WildcardType) {
            // For wildcard types like "? extends Number", use the first upper bound.
            WildcardType wildcardType = (WildcardType) type;
            Type[] upperBounds = wildcardType.getUpperBounds();
            if (upperBounds.length > 0) {
                return getRawClass(upperBounds[0]);
            }
            return Object.class; // safe default
        } else if (type instanceof TypeVariable) {
            // For type variables (like T), pick the first bound.
            TypeVariable<?> typeVar = (TypeVariable<?>) type;
            Type[] bounds = typeVar.getBounds();
            if (bounds.length > 0) {
                return getRawClass(bounds[0]);
            }
            return Object.class;
        } else {
            throw new IllegalArgumentException("Unknown type: " + type);
        }
    }

    /**
     * Extracts the component type of an array type.
     *
     * @param type the array type (can be a Class or GenericArrayType)
     * @return the component type, or null if not an array
     */
    public static Type extractArrayComponentType(Type type) {
        if (type == null) {
            return null;
        }
        if (type instanceof GenericArrayType) {
            return ((GenericArrayType) type).getGenericComponentType();
        } else if (type instanceof Class<?>) {
            Class<?> cls = (Class<?>) type;
            if (cls.isArray()) {
                return cls.getComponentType();
            }
        }
        return null;
    }

    /**
     * Determines whether the provided type (including its nested types) contains an unresolved type variable,
     * like T, V, etc. that needs to be bound (resolved).
     *
     * @param type the type to inspect
     * @return true if an unresolved type variable is found; false otherwise
     */
    public static boolean hasUnresolvedType(Type type) {
        if (type == null) {
            return false;
        }
        if (type instanceof TypeVariable) {
            return true;
        }
        if (type instanceof ParameterizedType) {
            ParameterizedType parameterizedType = (ParameterizedType) type;
            for (Type arg : typeArguments(parameterizedType)) {
                if (hasUnresolvedType(arg)) {
                    return true;
                }
            }
            Type ownerType = parameterizedType.getOwnerType();
            return ownerType != null && hasUnresolvedType(ownerType);
        }
        if (type instanceof WildcardType) {
            WildcardType wt = (WildcardType) type;
            for (Type bound : wt.getUpperBounds()) {
                if (hasUnresolvedType(bound)) {
                    return true;
                }
            }
            for (Type bound : wt.getLowerBounds()) {
                if (hasUnresolvedType(bound)) {
                    return true;
                }
            }
        }
        if (type instanceof GenericArrayType) {
            return hasUnresolvedType(((GenericArrayType) type).getGenericComponentType());
        }
        return false;
    }

    /**
     * Resolves a generic field type using the actual class of the target instance.
     * It handles type variables, parameterized types, generic array types, and wildcards.
     *
     * @param target    the target instance that holds the field
     * @param typeToResolve the declared generic type of the field
     * @return the resolved type
     */
    public static Type resolveTypeUsingInstance(Object target, Type typeToResolve) {
        Convention.throwIfNull(target, "target cannot be null");
        Type resolved = resolveType(target.getClass(), typeToResolve);
        // For raw instance resolution, if no concrete substitution was found,
        // use the first bound (which for an unbounded type variable defaults to Object.class).
        if (resolved instanceof TypeVariable) {
            resolved = firstBound((TypeVariable<?>) resolved);
        }
        return resolved;
    }

    /**
     * Public API: Resolves type variables in typeToResolve using the rootContext,
     * which should be the most concrete type (for example, Child.class).
     */
    public static Type resolveType(Type rootContext, Type typeToResolve) {
        if (!(rootContext instanceof Class) || typeToResolve == null) {
            // A root that is not a Class is resolved afresh: that is cheaper than finding where to keep its answer
            // (24.5 against 56 ns on JDK 21), and keeps nothing alive
            return resolveType(rootContext, rootContext, typeToResolve, new IdentitySet<>());
        }
        // Fast path: a class resolving the types of its own hierarchy (its fields, say) keeps them on itself, so a hit
        // needs no owner() walk
        Map<Type, Type> onRoot = resolutions(RESOLVED.get((Class<?>) rootContext), rootContext);
        Type resolved = onRoot.get(typeToResolve);
        if (resolved != null) {
            return resolved;
        }
        Class<?> owner = owner(rootContext, typeToResolve);
        if (owner != UNRELATED && owner != null) {
            // The answer may be one of TypeUtilities' own Type implementations: never keep it on a class that
            // outlives java-util's loader (a JDK class, when java-util sits in a webapp's or plugin's loader)
            owner = deeper(owner, TypeUtilities.class);
        }
        if (owner == UNRELATED || owner == null) {
            return resolveType(rootContext, rootContext, typeToResolve, new IdentitySet<>());
        }
        Map<Type, Type> resolutions = owner == rootContext ? onRoot : resolutions(RESOLVED.get(owner), rootContext);
        resolved = resolutions.get(typeToResolve);
        if (resolved == null) {
            resolved = resolveType(rootContext, rootContext, typeToResolve, new IdentitySet<>());
            if (resolved != null) {
                Type raced = resolutions.putIfAbsent(typeToResolve, resolved);
                if (raced != null) {
                    resolved = raced;
                }
            }
        }
        return resolved;
    }

    private static Map<Type, Type> resolutions(Map<Type, Map<Type, Type>> byRoot, Type rootContext) {
        Map<Type, Type> resolutions = byRoot.get(rootContext);
        if (resolutions == null) {
            Map<Type, Type> fresh = new ConcurrentHashMap<>();
            Map<Type, Type> raced = byRoot.putIfAbsent(rootContext, fresh);
            resolutions = raced != null ? raced : fresh;
        }
        return resolutions;
    }

    /**
     * Of the classes the two types refer to, the one whose ClassLoader has all the others' loaders as ancestors (the
     * bootstrap loader is everyone's): a cache entry for them can live in that class without keeping anything longer
     * than the class lives. {@link #UNRELATED} when two of the loaders are not in one line of delegation, or a type is
     * of a kind this does not know.
     */
    private static Class<?> owner(Type rootContext, Type typeToResolve) {
        return deeper(deeper(null, rootContext, 0), typeToResolve, 0);
    }

    private static Class<?> deeper(Class<?> owner, Type type, int depth) {
        if (owner == UNRELATED || type == null) {
            return owner;
        }
        if (depth > 32) {
            return UNRELATED;
        }
        if (type instanceof Class) {
            return deeper(owner, (Class<?>) type);
        }
        // A Type that is not a Class is an object of some implementing class, kept as a cache key. Only the JDK's
        // and TypeUtilities' own are known to have value equality and to outlive nothing: any other is resolved
        // afresh and kept nowhere (with identity equality, a fresh object per call added an entry per call; a
        // plugin's own ParameterizedType would have kept the plugin's loader).
        if (!isKnownTypeClass(type.getClass())) {
            return UNRELATED;
        }
        if (type instanceof ParameterizedType) {
            ParameterizedType pt = (ParameterizedType) type;
            owner = deeper(owner, pt.getRawType(), depth + 1);
            owner = deeper(owner, pt.getOwnerType(), depth + 1);
            for (Type arg : typeArguments(pt)) {
                owner = deeper(owner, arg, depth + 1);
            }
            return owner;
        }
        if (type instanceof GenericArrayType) {
            return deeper(owner, ((GenericArrayType) type).getGenericComponentType(), depth + 1);
        }
        if (type instanceof WildcardType) {
            WildcardType wt = (WildcardType) type;
            for (Type bound : wt.getUpperBounds()) {
                owner = deeper(owner, bound, depth + 1);
            }
            for (Type bound : wt.getLowerBounds()) {
                owner = deeper(owner, bound, depth + 1);
            }
            return owner;
        }
        if (type instanceof TypeVariable) {
            // A variable refers to where it is declared; its bounds are resolvable from there
            GenericDeclaration declaration = ((TypeVariable<?>) type).getGenericDeclaration();
            if (declaration instanceof Class) {
                return deeper(owner, (Class<?>) declaration);
            }
            if (declaration instanceof Member) {
                return deeper(owner, ((Member) declaration).getDeclaringClass());
            }
            return UNRELATED;
        }
        return UNRELATED;
    }

    private static boolean isKnownTypeClass(Class<?> c) {
        return c == ParameterizedTypeImpl.class || c == WildcardTypeImpl.class || c == GenericArrayTypeImpl.class
                || c.getClassLoader() == null;
    }

    private static Class<?> deeper(Class<?> owner, Class<?> c) {
        if (owner == null) {
            return c;
        }
        ClassLoader loader = c.getClassLoader();
        if (loader == null) {
            return owner;               // a bootstrap class is everyone's: no need for the owner's loader
        }
        ClassLoader ownerLoader = owner.getClassLoader();
        if (ownerLoader == loader || isAncestor(loader, ownerLoader)) {
            return owner;
        }
        return isAncestor(ownerLoader, loader) ? c : UNRELATED;
    }

    /** True if {@code ancestor} is {@code loader} or one of its parents (null, the bootstrap loader, is everyone's). */
    private static boolean isAncestor(ClassLoader ancestor, ClassLoader loader) {
        if (ancestor == null) {
            return true;
        }
        for (ClassLoader l = loader; l != null; l = l.getParent()) {
            if (l == ancestor) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the array class for a given component type, using a cache to avoid
     * repeated Array.newInstance() allocations.
     *
     * @param componentClass the component type of the array
     * @return the array class (e.g., String[].class for String.class)
     */
    private static Class<?> getArrayClass(Class<?> componentClass) {
        return ARRAY_CLASS_CACHE.get(componentClass);
    }

    /**
     * Recursively resolves typeToResolve using:
     * - rootContext: the most concrete type (never changes)
     * - currentContext: the immediate context (may change as we climb the hierarchy)
     * - visited: to avoid cycles
     */
    private static Type resolveType(Type rootContext, Type currentContext, Type typeToResolve, Set<Type> visited) {
        if (typeToResolve == null) {
            return null;
        }
        if (typeToResolve instanceof TypeVariable) {
            return processTypeVariable(rootContext, currentContext, (TypeVariable<?>) typeToResolve, visited);
        }
        if (visited.contains(typeToResolve)) {
            return typeToResolve;
        }
        visited.add(typeToResolve);
        try {
            if (typeToResolve instanceof ParameterizedType) {
                ParameterizedType pt = (ParameterizedType) typeToResolve;
                Type[] args = typeArguments(pt);
                Type[] resolvedArgs = new Type[args.length];
                // The arguments are written where the type is, so mean what they mean there: the A of a Pair<B, A> is not
                // that Pair's own first argument. Resolved against pt, a Node<T> field of a Node<Item> was Node<Object>.
                for (int i = 0; i < args.length; i++) {
                    resolvedArgs[i] = resolveType(rootContext, currentContext, args[i], visited);
                }
                Type ownerType = pt.getOwnerType();
                if (ownerType != null) {
                    ownerType = resolveType(rootContext, currentContext, ownerType, visited);
                }
                ParameterizedTypeImpl result = new ParameterizedTypeImpl((Class<?>) pt.getRawType(), resolvedArgs, ownerType);
                return result;
            } else if (typeToResolve instanceof GenericArrayType) {
                GenericArrayType gat = (GenericArrayType) typeToResolve;
                Type resolvedComp = resolveType(rootContext, currentContext, gat.getGenericComponentType(), visited);
                if (resolvedComp instanceof Class) {
                    // T[] with T an Integer is Integer[].class, as reflection gives a non-generic array: a
                    // GenericArrayType printed Integer[] but was not equal to it
                    return getArrayClass((Class<?>) resolvedComp);
                }
                return new GenericArrayTypeImpl(resolvedComp);
            } else if (typeToResolve instanceof WildcardType) {
                WildcardType wt = (WildcardType) typeToResolve;
                // Get bounds arrays. WildcardTypeImpl.getXxxBounds() already returns clones,
                // so we only need to clone for external WildcardType implementations.
                boolean needsClone = !(wt instanceof WildcardTypeImpl);
                Type[] upperBounds = wt.getUpperBounds();
                Type[] lowerBounds = wt.getLowerBounds();
                if (needsClone) {
                    upperBounds = upperBounds.clone();
                    lowerBounds = lowerBounds.clone();
                }
                for (int i = 0; i < upperBounds.length; i++) {
                    upperBounds[i] = resolveType(rootContext, currentContext, upperBounds[i], visited);
                }
                for (int i = 0; i < lowerBounds.length; i++) {
                    lowerBounds[i] = resolveType(rootContext, currentContext, lowerBounds[i], visited);
                }
                return new WildcardTypeImpl(upperBounds, lowerBounds);
            } else {
                return typeToResolve;
            }
        } finally {
            visited.remove(typeToResolve);
        }
    }

    private static Type processTypeVariable(Type rootContext, Type currentContext, TypeVariable<?> typeVar, Set<Type> visited) {
        if (visited.contains(typeVar)) {
            return typeVar;
        }
        visited.add(typeVar);

        try {
            // TypeVariable can be declared on Method or Constructor, not just Class.
            // For method-level type variables, we cannot resolve via class hierarchy.
            if (!(typeVar.getGenericDeclaration() instanceof Class)) {
                return firstBound(typeVar);
            }

            Type resolved = null;

            if (currentContext instanceof ParameterizedType) {
                resolved = resolveTypeVariableFromParentType(currentContext, typeVar);
                if (resolved == typeVar) {
                    resolved = null;
                }
            }

            Class<?> declaringClass = (Class<?>) typeVar.getGenericDeclaration();
            Class<?> currentRaw = getRawClass(currentContext);

            if (resolved == null && (!declaringClass.equals(currentRaw))) {
                ParameterizedType pType = findParameterizedType(rootContext, declaringClass);
                if (pType == null) {
                    pType = findInOwnerTypes(rootContext, declaringClass);
                }

                if (pType != null) {
                    TypeVariable<?>[] declaredVars = declaringClass.getTypeParameters();

                    for (int i = 0; i < declaredVars.length; i++) {
                        if (declaredVars[i].getName().equals(typeVar.getName())) {
                            resolved = typeArguments(pType)[i];
                            break;
                        }
                    }
                }
            }

            if (resolved == null && currentContext instanceof Class) {
                resolved = climbGenericHierarchy(rootContext, currentContext, typeVar, visited);
            }

            if (resolved != null && hasUnresolvedType(resolved)) {
                // a variable, or a type built from one (Parent<List<X>> gives List<X>): resolve it in turn
                resolved = resolveType(rootContext, rootContext, resolved, visited);
            }

            if (resolved == null) {
                // Nothing binds it (a raw root): its bound, which is what a raw type means. A bare T was left T
                // while the T in List<T> became its bound.
                resolved = firstBound(typeVar);
            }
            return resolved;
        } finally {
            visited.remove(typeVar);
        }
    }

    /**
     * Climb up the generic inheritance chain (superclass then interfaces) starting from currentContext,
     * using rootContext for full resolution.
     */
    private static Type climbGenericHierarchy(Type rootContext, Type currentContext, TypeVariable<?> typeVar, Set<Type> visited) {
        Class<?> declaringClass = (Class<?>) typeVar.getGenericDeclaration();
        Class<?> contextClass = getRawClass(currentContext);
        if (contextClass != null && declaringClass.equals(contextClass)) {
            // Found the declaring class; try to locate its parameterized type in the rootContext.
            ParameterizedType pType = findParameterizedType(rootContext, declaringClass);
            if (pType != null) {
                TypeVariable<?>[] declaredVars = declaringClass.getTypeParameters();
                for (int i = 0; i < declaredVars.length; i++) {
                    if (declaredVars[i].getName().equals(typeVar.getName())) {
                        return typeArguments(pType)[i];
                    }
                }
            }
        }
        if (currentContext instanceof ParameterizedType) {
            ParameterizedType pt = (ParameterizedType) currentContext;
            Type resolved = climbGenericHierarchy(rootContext, pt.getRawType(), typeVar, visited);
            if (resolved != null && !(resolved instanceof TypeVariable)) {
                return resolved;
            }
        }
        if (contextClass == null) {
            return null;
        }
        // Try the generic superclass, then each generic interface: one of them may bind typeVar. (The supertype
        // itself is not an answer: resolving it and returning that made Holder<T> extends Base give T = Base.)
        Type superType = contextClass.getGenericSuperclass();
        if (superType != null && !superType.equals(Object.class)) {
            Type resolved = climbGenericHierarchy(rootContext, superType, typeVar, visited);
            if (resolved != null && !(resolved instanceof TypeVariable)) {
                return resolved;
            }
        }
        for (Type iface : contextClass.getGenericInterfaces()) {
            Type resolved = climbGenericHierarchy(rootContext, iface, typeVar, visited);
            if (resolved != null && !(resolved instanceof TypeVariable)) {
                return resolved;
            }
        }
        return null;
    }

    /**
     * Recursively searches the hierarchy of 'context' for a ParameterizedType whose raw type equals target.
     */
    private static ParameterizedType findParameterizedType(Type context, Class<?> target) {
        if (context instanceof ParameterizedType) {
            ParameterizedType pt = (ParameterizedType) context;
            if (target.equals(pt.getRawType())) {
                return pt;
            }
        }
        Class<?> clazz = getRawClass(context);
        if (clazz != null) {
            for (Type iface : clazz.getGenericInterfaces()) {
                ParameterizedType pt = findParameterizedType(iface, target);
                if (pt != null) {
                    return pt;
                }
            }
            Type superType = clazz.getGenericSuperclass();
            if (superType != null) {
                return findParameterizedType(superType, target);
            }
        }
        return null;
    }
    
    /**
     * The owner type that binds a variable of an enclosing class: {@code OC<String>} in {@code OC<String>.Inner}, for
     * OC's T used inside Inner. Searched, with each owner's hierarchy, only after the hierarchy of the type itself.
     */
    private static ParameterizedType findInOwnerTypes(Type context, Class<?> target) {
        Type owner = context instanceof ParameterizedType ? ((ParameterizedType) context).getOwnerType() : null;
        for (int depth = 0; owner instanceof ParameterizedType && depth < 32; depth++) {
            ParameterizedType found = findParameterizedType(owner, target);
            if (found != null) {
                return found;
            }
            owner = ((ParameterizedType) owner).getOwnerType();
        }
        return null;
    }

    /**
     * Helper method that, given a type (if it is parameterized), checks whether it
     * maps the given type variable to a concrete type.
     *
     * @param parentType the type to inspect (may be null)
     * @param typeToResolve   the type variable to resolve
     * @return the resolved type if found, or null otherwise
     */
    private static Type resolveTypeVariableFromParentType(Type parentType, TypeVariable<?> typeToResolve) {
        if (parentType instanceof ParameterizedType) {
            ParameterizedType pt = (ParameterizedType) parentType;
            // Get the type parameters declared on the raw type.
            TypeVariable<?>[] typeParams = ((Class<?>) pt.getRawType()).getTypeParameters();
            Type[] actualTypes = typeArguments(pt);
            for (int i = 0; i < typeParams.length; i++) {
                if (typeParams[i].equals(typeToResolve)) {
                    return actualTypes[i];
                }
            }
        }
        return null;
    }

    /** A parameterized type's arguments, to read only: TypeUtilities' own without a copy. */
    private static Type[] typeArguments(ParameterizedType type) {
        return type instanceof ParameterizedTypeImpl ? ((ParameterizedTypeImpl) type).args
                : type.getActualTypeArguments();
    }

    /**
     * Returns the first bound of the type variable, or Object.class if none exists.
     *
     * @param tv the type variable
     * @return the first bound
     */
    private static Type firstBound(TypeVariable<?> tv) {
        Type[] bounds = tv.getBounds();
        return bounds.length > 0 ? bounds[0] : Object.class;
    }

    /**
     * Infers the element type contained within a generic container type.
     * <p>
     * This method examines the container’s generic signature and returns the type argument
     * that represents the element or value type. For example, in a Map the value type is used,
     * in a Collection the sole generic parameter is used, and in an array the component type is used.
     * </p>
     *
     * @param container the full container type, e.g.
     *                  {@code Map<String, List<Point>>} (infers {@code List<Point>}),
     *                  {@code List<Person>} (infers {@code Person}),
     *                  {@code Point[]} (infers {@code Point})
     * @param fieldGenericType the declared generic type of the field
     * @return the resolved element type based on the container's type, e.g. {@code List<Point>}, {@code Person}, or {@code Point}
     */
    public static Type inferElementType(Type container, Type fieldGenericType) {
        if (container instanceof ParameterizedType) {
            ParameterizedType pt = (ParameterizedType) container;
            Class<?> raw = getRawClass(pt.getRawType());
            Type element;
            if (Map.class.isAssignableFrom(raw)) {
                ContainerArguments known = CONTAINER_ARGUMENTS.get(raw);
                element = known.argument(known.mapValue, known.mapValueIndex, typeArguments(pt));
            } else if (Collection.class.isAssignableFrom(raw)) {
                ContainerArguments known = CONTAINER_ARGUMENTS.get(raw);
                element = known.argument(known.collectionElement, known.collectionElementIndex, typeArguments(pt));
            } else if (raw.isArray()) {
                // For custom ParameterizedType implementations with array raw types.
                // Standard Java arrays cannot be parameterized, but custom implementations may use this.
                Type[] typeArgs = typeArguments(pt);
                element = typeArgs.length >= 1 ? typeArgs[0] : null;
            } else {
                return Object.class;            // for other types, Object
            }
            return element != null ? element : fieldGenericType;
        }
        Type component = extractArrayComponentType(container);
        return component != null ? component : fieldGenericType;
    }

    /**
     * Infers the key type of a Map container type, through its class hierarchy: {@code Map<String, Integer>} gives
     * String, and so does {@code StringMap<Integer>} where {@code StringMap<V> extends HashMap<String, V>} -- its one
     * argument is the value's, not the key's. A container class whose hierarchy fixes the key gives that key
     * ({@code Names extends HashMap<String, Integer>}: String).
     *
     * @param container the container type, e.g. {@code Map<Long, String>} or {@code StringMap<Integer>}
     * @return the key type, or null when the container is not a Map or does not say what its keys are (a raw HashMap)
     */
    public static Type inferKeyType(Type container) {
        Class<?> raw = getRawClass(container);
        if (raw == null || !Map.class.isAssignableFrom(raw)) {
            return null;
        }
        ContainerArguments known = CONTAINER_ARGUMENTS.get(raw);
        Type[] args = container instanceof ParameterizedType ? typeArguments((ParameterizedType) container) : null;
        if (args == null && known.mapKeyIndex >= 0) {
            return null;                    // a raw container: its own type parameter, unbound
        }
        Type key = known.argument(known.mapKey, known.mapKeyIndex, args);
        return key == null || hasUnresolvedType(key) ? null : key;
    }

    /**
     * Per container class: its type parameters, and Map's key and value types and Collection's element type in
     * terms of them (HashMap: its K and V; MultiMap<K, V> extends HashMap<K, List<V>>: K and List<V>), worked out
     * once, since walking the generic supertypes costs 40-80 ns. Each refers only to the class's own type variables.
     */
    private static final class ContainerArguments {
        final TypeVariable<?>[] params;
        final Type mapKey;
        final Type mapValue;
        final Type collectionElement;
        final int mapKeyIndex;              // which of params mapKey is, or -1 (then it is substituted)
        final int mapValueIndex;            // which of params mapValue is, or -1 (then it is substituted)
        final int collectionElementIndex;

        ContainerArguments(Class<?> raw) {
            params = raw.getTypeParameters();
            boolean map = Map.class.isAssignableFrom(raw);
            mapKey = map ? typeArgumentOf(raw, params, Map.class, 0, 0) : null;
            mapValue = map ? typeArgumentOf(raw, params, Map.class, 1, 0) : null;
            collectionElement = Collection.class.isAssignableFrom(raw)
                    ? typeArgumentOf(raw, params, Collection.class, 0, 0) : null;
            mapKeyIndex = indexOf(mapKey);
            mapValueIndex = indexOf(mapValue);
            collectionElementIndex = indexOf(collectionElement);
        }

        private int indexOf(Type type) {
            for (int i = 0; i < params.length; i++) {
                if (params[i].equals(type)) {
                    return i;
                }
            }
            return -1;
        }

        /** {@code type} for a container with these arguments: the index-th argument, or by substitution. */
        Type argument(Type type, int index, Type[] args) {
            if (index >= 0) {
                return index < args.length ? args[index] : null;
            }
            return substitute(type, params, args);
        }
    }

    private static final ClassValue<ContainerArguments> CONTAINER_ARGUMENTS = new ClassValue<ContainerArguments>() {
        @Override
        protected ContainerArguments computeValue(Class<?> raw) {
            return new ContainerArguments(raw);
        }
    };

    /**
     * The {@code index}-th type argument that {@code target} (Map, Collection) receives from {@code raw} given
     * {@code args}, following the arguments up the hierarchy by substitution only (StringMap<V> extends
     * Map<String, V>: Map's value type is StringMap's first argument). A variable no argument binds stays a variable,
     * never its bound. Null if a raw supertype on the way leaves it unknown.
     */
    private static Type typeArgumentOf(Class<?> raw, Type[] args, Class<?> target, int index, int depth) {
        if (raw == target) {
            return args != null && index < args.length ? args[index] : null;
        }
        if (depth > 32) {
            return null;
        }
        TypeVariable<?>[] params = raw.getTypeParameters();
        Type superclass = raw.getGenericSuperclass();
        Type[] interfaces = raw.getGenericInterfaces();
        for (int i = -1; i < interfaces.length; i++) {
            Type supertype = i < 0 ? superclass : interfaces[i];
            Class<?> superRaw = supertype == null ? null : getRawClass(supertype);
            if (superRaw == null || !target.isAssignableFrom(superRaw)) {
                continue;
            }
            Type[] superArgs = null;
            if (supertype instanceof ParameterizedType) {
                Type[] declared = typeArguments((ParameterizedType) supertype);
                superArgs = new Type[declared.length];
                for (int k = 0; k < declared.length; k++) {
                    superArgs[k] = substitute(declared[k], params, args);
                }
            }
            Type found = typeArgumentOf(superRaw, superArgs, target, index, depth + 1);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** {@code type} with each of {@code params} replaced by the matching one of {@code args}, where there is one. */
    private static Type substitute(Type type, TypeVariable<?>[] params, Type[] args) {
        if (type == null) {
            return null;
        }
        if (type instanceof TypeVariable) {
            for (int i = 0; i < params.length; i++) {
                if (params[i].equals(type)) {
                    return args != null && i < args.length ? args[i] : type;
                }
            }
            return type;
        }
        if (type instanceof ParameterizedType) {
            ParameterizedType pt = (ParameterizedType) type;
            Type[] typeArgs = typeArguments(pt);
            Type[] substituted = new Type[typeArgs.length];
            boolean changed = false;
            for (int i = 0; i < typeArgs.length; i++) {
                substituted[i] = substitute(typeArgs[i], params, args);
                changed |= substituted[i] != typeArgs[i];
            }
            Type owner = pt.getOwnerType() == null ? null : substitute(pt.getOwnerType(), params, args);
            changed |= owner != pt.getOwnerType();
            return changed ? new ParameterizedTypeImpl((Class<?>) pt.getRawType(), substituted, owner) : type;
        }
        if (type instanceof GenericArrayType) {
            Type component = ((GenericArrayType) type).getGenericComponentType();
            Type substituted = substitute(component, params, args);
            return substituted != component ? new GenericArrayTypeImpl(substituted) : type;
        }
        if (type instanceof WildcardType) {
            WildcardType wildcard = (WildcardType) type;
            Type[] upper = wildcard.getUpperBounds();
            Type[] lower = wildcard.getLowerBounds();
            boolean changed = false;
            for (int i = 0; i < upper.length; i++) {
                Type t = substitute(upper[i], params, args);
                changed |= t != upper[i];
                upper[i] = t;
            }
            for (int i = 0; i < lower.length; i++) {
                Type t = substitute(lower[i], params, args);
                changed |= t != lower[i];
                lower[i] = t;
            }
            return changed ? new WildcardTypeImpl(upper, lower) : type;
        }
        return type;
    }

    // --- Internal implementations of Type interfaces ---

    /**
     * A simple implementation of ParameterizedType.
     */
    private static class ParameterizedTypeImpl implements ParameterizedType {
        private final Class<?> raw;
        private final Type[] args;
        private final Type owner;

        public ParameterizedTypeImpl(Class<?> raw, Type[] args, Type owner) {
            this.raw = raw;
            this.args = args.clone();
            this.owner = owner;
        }

        @Override
        public Type[] getActualTypeArguments() {
            return args.clone();        // a copy, as the JDK's: the instance is shared through the cache
        }

        @Override
        public Type getRawType() {
            return raw;
        }

        @Override
        public Type getOwnerType() {
            return owner;
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append(raw.getName());
            if (args != null && args.length > 0) {
                sb.append("<");
                for (int i = 0; i < args.length; i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    sb.append(args[i].getTypeName());
                }
                sb.append(">");
            }
            return sb.toString();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof ParameterizedType)) {
                return false;
            }
            ParameterizedType that = (ParameterizedType) o;
            return Objects.equals(raw, that.getRawType()) &&
                    Objects.equals(owner, that.getOwnerType()) &&
                    Arrays.equals(args, typeArguments(that));
        }

        @Override
        public int hashCode() {
            // The JDK's formula: equals() holds both ways with the JDK's ParameterizedType, so must the hash
            return Arrays.hashCode(args) ^ Objects.hashCode(owner) ^ Objects.hashCode(raw);
        }
    }

    /**
     * A simple implementation of GenericArrayType.
     */
    private static class GenericArrayTypeImpl implements GenericArrayType {
        private final Type componentType;

        public GenericArrayTypeImpl(Type componentType) {
            this.componentType = componentType;
        }

        @Override
        public Type getGenericComponentType() {
            return componentType;
        }

        @Override
        public String toString() {
            return componentType.getTypeName() + "[]";
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof GenericArrayType)) {
                return false;
            }
            GenericArrayType that = (GenericArrayType) o;
            return Objects.equals(componentType, that.getGenericComponentType());
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(componentType);
        }
    }

    /**
     * A simple implementation of WildcardType.
     */
    private static class WildcardTypeImpl implements WildcardType {
        private final Type[] upperBounds;
        private final Type[] lowerBounds;

        /**
         * Constructor takes ownership of arrays without cloning.
         * Since this is a private inner class, all callers are within TypeUtilities
         * and are responsible for not modifying the arrays after passing them.
         */
        WildcardTypeImpl(Type[] upperBounds, Type[] lowerBounds) {
            this.upperBounds = upperBounds != null ? upperBounds : new Type[]{Object.class};
            this.lowerBounds = lowerBounds != null ? lowerBounds : new Type[0];
        }

        @Override
        public Type[] getUpperBounds() {
            return upperBounds.clone();
        }

        @Override
        public Type[] getLowerBounds() {
            return lowerBounds.clone();
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder("?");
            if (upperBounds.length > 0 && !(upperBounds.length == 1 && upperBounds[0] == Object.class)) {
                sb.append(" extends ");
                for (int i = 0; i < upperBounds.length; i++) {
                    if (i > 0) sb.append(" & ");
                    sb.append(upperBounds[i].getTypeName());
                }
            }
            if (lowerBounds.length > 0) {
                sb.append(" super ");
                for (int i = 0; i < lowerBounds.length; i++) {
                    if (i > 0) sb.append(" & ");
                    sb.append(lowerBounds[i].getTypeName());
                }
            }
            return sb.toString();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof WildcardType)) {
                return false;
            }
            WildcardType that = (WildcardType) o;
            return Arrays.equals(upperBounds, that.getUpperBounds()) &&
                    Arrays.equals(lowerBounds, that.getLowerBounds());
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(lowerBounds) ^ Arrays.hashCode(upperBounds);     // the JDK's formula, as above
        }
    }
}
