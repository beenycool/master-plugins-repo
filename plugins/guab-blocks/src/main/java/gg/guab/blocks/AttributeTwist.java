package gg.guab.blocks;

/**
 * One attribute change applied by a jinx. The attribute is addressed by its
 * vanilla id so the registry can be unit-tested without a running server; the
 * runtime resolves the id to a Bukkit {@code Attribute} in {@link JinxManager}.
 *
 * @param attribute plain attribute id, e.g. {@code scale}
 * @param amount    modifier amount
 * @param operation how the amount is applied
 */
public record AttributeTwist(String attribute, double amount, Operation operation) {

    public enum Operation {
        ADD_NUMBER,
        ADD_SCALAR,
        MULTIPLY_SCALAR_1
    }
}
