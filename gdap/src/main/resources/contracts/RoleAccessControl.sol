// SPDX-License-Identifier: Apache-2.0
pragma solidity ^0.6.10;

/**
 * @title RoleAccessControl
 * @notice Minimal RBAC contract for FISCO BCOS 2.x evidence management.
 */
contract RoleAccessControl {
    address private _owner;
    mapping(address => bool) private _operators;

    event OwnershipTransferred(address indexed previousOwner, address indexed newOwner);
    event OperatorGranted(address indexed operator);
    event OperatorRevoked(address indexed operator);

    modifier onlyOwner() {
        require(msg.sender == _owner, "RoleAccessControl: caller is not owner");
        _;
    }

    modifier onlyOperator() {
        require(
            msg.sender == _owner || _operators[msg.sender],
            "RoleAccessControl: caller is not operator"
        );
        _;
    }

    constructor() public {
        _owner = msg.sender;
        _operators[msg.sender] = true;
        emit OwnershipTransferred(address(0), msg.sender);
        emit OperatorGranted(msg.sender);
    }

    function owner() public view returns (address) {
        return _owner;
    }

    function isOperator(address account) public view returns (bool) {
        return account == _owner || _operators[account];
    }

    function grantOperator(address account) external onlyOwner {
        require(account != address(0), "RoleAccessControl: zero address");
        _operators[account] = true;
        emit OperatorGranted(account);
    }

    function revokeOperator(address account) external onlyOwner {
        require(account != address(0), "RoleAccessControl: zero address");
        _operators[account] = false;
        emit OperatorRevoked(account);
    }

    function transferOwnership(address newOwner) external onlyOwner {
        require(newOwner != address(0), "RoleAccessControl: zero address");
        address prev = _owner;
        _owner = newOwner;
        _operators[newOwner] = true;
        emit OwnershipTransferred(prev, newOwner);
    }
}
