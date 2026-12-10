/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier.argument;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface CustomArgumentType<T, N> extends com.mojang.brigadier.arguments.ArgumentType<T> {

    public T parse(com.mojang.brigadier.StringReader arg0) throws com.mojang.brigadier.exceptions.CommandSyntaxException;

    public com.mojang.brigadier.arguments.ArgumentType<N> getNativeType();

    public default java.util.Collection<java.lang.String> getExamples() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <S> java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> listSuggestions(com.mojang.brigadier.context.CommandContext<S> arg0, com.mojang.brigadier.suggestion.SuggestionsBuilder arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public interface Converted<T, N> extends io.papermc.paper.command.brigadier.argument.CustomArgumentType<T, N> {

        public default T parse(com.mojang.brigadier.StringReader arg0) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public T convert(N arg0) throws com.mojang.brigadier.exceptions.CommandSyntaxException;
    }
}
