package dev.aktus.coresmp.module.economy;

/** Why money moved. Stored by name in economy_transactions.type, so never rename a constant. */
public enum TxType {
    PAY,
    ADMIN_GIVE,
    ADMIN_TAKE,
    ADMIN_SET,
    PLUGIN_DEPOSIT,
    PLUGIN_WITHDRAW,
    STARTING_BALANCE
}
